/*
 * SchedulingService.java
 *
 * Application-layer service that generates and ranks scheduling suggestions for a
 * draft event, applying the room and invitee rules to every candidate, confirms a
 * chosen suggestion after checking it again, cancels scheduled events, records
 * attendance responses, refusing acceptance in a closed room, and finds the scheduled
 * events that need a new plan because of a closure.
 */
package com.campusplan.application.scheduling;

import com.campusplan.application.command.CommandHistory;
import com.campusplan.application.command.SaveRecordCommand;
import com.campusplan.domain.AttendanceResponse;
import com.campusplan.domain.Availability;
import com.campusplan.domain.AvailabilityInterval;
import com.campusplan.domain.Event;
import com.campusplan.domain.EventDetails;
import com.campusplan.domain.EventStatus;
import com.campusplan.domain.Room;
import com.campusplan.domain.RoomClosures;
import com.campusplan.domain.ValidationException;
import com.campusplan.persistence.AvailabilityRepository;
import com.campusplan.persistence.ClosureRepository;
import com.campusplan.persistence.EventRepository;
import com.campusplan.persistence.InMemoryClosureRepository;
import com.campusplan.persistence.RoomRepository;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Finds the best rooms and times for a draft event (FR-04), schedules the one the organizer
 * picks, and cancels scheduled events (FR-05). The search only reads storage and reserves
 * nothing; confirming checks the choice against the same rules and the current data before saving it.
 *
 * <p>A candidate is one room and one start on a 30-minute boundary, within the date window
 * and opening hours. Room rules are applied in order and the first failure rejects the
 * candidate for its room. Otherwise each invitee is checked against every invitee rule, and
 * the candidate is rejected for attendance if fewer than the minimum are eligible.
 *
 * <p>A SCHEDULED event whose room is closed at any minute of its time needs a replan (CR-01). The
 * NEEDS_REPLAN flag is worked out from the current closures each time it is asked for and is never
 * stored, so it clears as soon as the last overlapping closure is removed or the event is cancelled.
 *
 * <p>Scheduling and cancelling go through a {@link CommandHistory}, so they can be undone and
 * redone (FR-08). The room reservation is part of the event record, so it is restored with it.
 */
public class SchedulingService {

    /** Most suggestions returned. */
    public static final int MAX_SUGGESTIONS = 5;

    /** Room rules, applied in order; the first failure is the candidate's rejection. */
    private static final List<RoomRule> ROOM_RULES =
            List.of(new CapacityRule(), new FeatureRule(), new RoomOpenRule(), new RoomFreeRule());

    /** Invitee rules; an invitee is eligible only if every rule passes. */
    private static final List<InviteeRule> INVITEE_RULES =
            List.of(new AvailabilityRule(), new NoConflictRule());

    /** Where events are stored. */
    private final EventRepository events;

    /** The room catalogue. */
    private final RoomRepository rooms;

    /** Where availability is stored. */
    private final AvailabilityRepository availability;

    /** Where room closures are stored. */
    private final ClosureRepository closures;

    /** Runs every change so it can be undone and redone. */
    private final CommandHistory history;

    /**
     * Creates a service over the given storage, with no room closures.
     *
     * @param events       event storage
     * @param rooms        the room catalogue
     * @param availability availability storage
     */
    public SchedulingService(EventRepository events, RoomRepository rooms, AvailabilityRepository availability) {
        this(events, rooms, availability, new InMemoryClosureRepository(), new CommandHistory());
    }

    /**
     * Creates a service over the given storage that records its changes in a shared history.
     *
     * @param events       event storage
     * @param rooms        the room catalogue
     * @param availability availability storage
     * @param closures     room closure storage
     * @param history      undo and redo history shared by every service in the session
     */
    public SchedulingService(EventRepository events, RoomRepository rooms, AvailabilityRepository availability,
                             ClosureRepository closures, CommandHistory history) {
        this.events = events;
        this.rooms = rooms;
        this.availability = availability;
        this.closures = closures;
        this.history = history;
    }

    /**
     * Generates the top suggestions for a draft event, ranked by eligible count (highest
     * first), then date and time, then unused seats (fewest first), then room ID.
     *
     * @param eventId ID of the event, ignoring surrounding whitespace
     * @return up to {@link #MAX_SUGGESTIONS} suggestions and the rejection counts
     * @throws ValidationException if no event has the ID or the event is not a draft
     */
    public SuggestionResult suggest(String eventId) {
        Event event = find(eventId);
        if (event.status() != EventStatus.DRAFT) {
            throw new ValidationException("Only DRAFT events can get suggestions; event "
                    + event.id() + " is " + event.status() + ".");
        }

        return generateSuggestions(event, snapshot());
    }

    /**
     * Generates replacement suggestions for a scheduled event,
     * excluding its own reservation and attendance commitments.
     *
     * @param eventId ID of the scheduled event
     * @return ranked replacement suggestions and rejection counts
     * @throws ValidationException if the event is unknown or not scheduled
     */
    public SuggestionResult suggestReplacements(String eventId) {
        Event event = find(eventId);

        if (event.status() != EventStatus.SCHEDULED) {
            throw new ValidationException(
                    "Only SCHEDULED events can get replacement suggestions; event "
                            + event.id() + " is " + event.status() + ".");
        }

        return generateSuggestions(event, snapshotExcluding(event.id()));
    }

    /**
     * Generates ranked suggestions using the supplied scheduling snapshot.
     *
     * @param event    the event being planned
     * @param schedule the existing reservations, availability and closures
     * @return ranked suggestions and rejection counts
     */
    private SuggestionResult generateSuggestions(Event event, Schedule schedule) {
        Map<String, Room> roomsById = new LinkedHashMap<>();
        rooms.findAll().forEach(room -> roomsById.put(room.id(), room));
        int invitees = event.details().inviteeIds().size();

        List<Suggestion> valid = new ArrayList<>();
        int rejectedForRoom = 0;
        int rejectedForAttendance = 0;
        for (AvailabilityInterval slot : slots(event.details())) {
            for (Room room : roomsById.values()) {
                if (event.status() == EventStatus.SCHEDULED && room.id().equals(event.roomId()) && slot.equals(event.slot())) {
                    continue;
                }
                if (roomFailure(event, room, slot, schedule).isPresent()) {
                    rejectedForRoom++;
                    continue;
                }
                Suggestion candidate = explain(event, room, slot, schedule);
                if (candidate.eligibleCount() < event.details().minimumAttendance()) {
                    rejectedForAttendance++;
                } else {
                    valid.add(candidate);
                }
            }
        }

        Comparator<Suggestion> ranking = Comparator.comparingInt(Suggestion::eligibleCount).reversed()
                .thenComparing(Suggestion::slot)
                .thenComparingInt(s -> roomsById.get(s.roomId()).capacity() - invitees)
                .thenComparing(Suggestion::roomId);
        List<Suggestion> top = valid.stream().sorted(ranking).limit(MAX_SUGGESTIONS).toList();
        return new SuggestionResult(top, rejectedForRoom, rejectedForAttendance);
    }

    /**
     * Previews a replacement for a scheduled event without changing
     * its reservation, attendance responses or rescheduling history.
     *
     * @param eventId ID of the scheduled event
     * @param chosen the proposed replacement suggestion
     * @return the validated replacement and its consequences
     * @throws ValidationException if the replacement is invalid
     */
    public ReplacementPreview previewReplacement(String eventId, Suggestion chosen) {
        Event event = find(eventId);

        if (event.status() != EventStatus.SCHEDULED) {
            throw new ValidationException(
                    "Only SCHEDULED events can be rescheduled.");
        }

        if (chosen == null || chosen.slot() == null) {
            throw new ValidationException(
                    "A replacement suggestion is required.");
        }

        AvailabilityInterval slot = chosen.slot();

        if (event.roomId().equals(chosen.roomId())
                && event.slot().equals(slot)) {
            throw new ValidationException(
                    "The replacement must differ from the current plan.");
        }

        Room room = rooms.findAll().stream()
                .filter(r -> r.id().equals(chosen.roomId()))
                .findFirst()
                .orElseThrow(() -> new ValidationException(
                        "No room with ID " + chosen.roomId() + "."));

        if (!slots(event.details()).contains(slot)) {
            throw new ValidationException(
                    "The replacement time does not fit the event's planning requirements.");
        }

        Schedule schedule = snapshotExcluding(event.id());

        Optional<String> roomProblem =
                roomFailure(event, room, slot, schedule);

        if (roomProblem.isPresent()) {
            throw new ValidationException(
                    "That replacement is no longer valid: "
                            + roomProblem.get() + ".");
        }

        Suggestion proposed = explain(event, room, slot, schedule);

        if (proposed.eligibleCount() < event.details().minimumAttendance()) {
            throw new ValidationException(
                    "That replacement is no longer valid: only "
                            + proposed.eligibleCount() + " of "
                            + event.details().inviteeIds().size()
                            + " invitees can attend, fewer than the minimum of "
                            + event.details().minimumAttendance() + ".");
        }

        List<String> losingEligibility = event.details().inviteeIds().stream()
                .filter(studentId -> INVITEE_RULES.stream()
                        .allMatch(rule -> rule.check(
                                studentId, event.slot(), schedule).isEmpty()))
                .filter(studentId -> !proposed.eligible().contains(studentId))
                .toList();

        Map<String, AttendanceResponse> responsesToReset =
                new LinkedHashMap<>();

        if (!event.slot().equals(slot)) {
            event.responses().forEach((studentId, response) -> {
                if (response != AttendanceResponse.PENDING) {
                    responsesToReset.put(studentId, response);
                }
            });
        }

        return new ReplacementPreview(
                event, proposed, losingEligibility, responsesToReset);
    }

    /**
     * Confirms a previously previewed replacement after revalidating
     * it against the current scheduling data.
     *
     * The reservation, attendance responses and rescheduling history
     * are updated together as one undoable operation.
     *
     * @param preview the replacement previously shown to the organizer
     * @return the stored event with its replacement reservation
     * @throws ValidationException if the preview is missing, outdated
     *                             or no longer valid
     */
    public Event confirmReplacement(ReplacementPreview preview) {
        if (preview == null) {
            throw new ValidationException(
                    "A replacement preview is required.");
        }

        Event event = find(preview.original().id());

        // Do not confirm a preview if the original event has changed.
        if (!event.equals(preview.original())) {
            throw new ValidationException(
                    "The event has changed since the preview. "
                            + "Generate a new replacement preview.");
        }

        // Recheck the proposed replacement against current scheduling data.
        ReplacementPreview current = previewReplacement(
                event.id(), preview.proposed());

        // Require another preview if the consequences have changed.
        if (!current.equals(preview)) {
            throw new ValidationException(
                    "The replacement has changed since the preview. "
                            + "Generate a new replacement preview.");
        }

        Suggestion proposed = current.proposed();

        Event replacement = event.reschedule(
                proposed.roomId(), proposed.slot());

        history.run(SaveRecordCommand.replace(
                "Reschedule event " + event.id() + " "
                        + event.details().title()
                        + " in " + proposed.roomId()
                        + " on " + proposed.slot().date()
                        + " " + proposed.slot().start()
                        + "-" + proposed.slot().end(),
                event, replacement, events::save));

        return replacement;
    }

    /**
     * Schedules a draft event in a suggested room and time, reserving the room. Showing a
     * suggestion reserved nothing, so every rule is checked again against the current data
     * first. Responses are not changed; eligible invitees are not accepted automatically.
     *
     * @param eventId ID of the event, ignoring surrounding whitespace
     * @param chosen  a suggestion previously returned by {@link #suggest}; only its room and time are used
     * @return the stored, scheduled event
     * @throws ValidationException if the event is unknown or not a draft, the room is unknown, the time
     *                             does not fit the event, or the suggestion is no longer valid; nothing is changed
     */
    public Event confirm(String eventId, Suggestion chosen) {
        Event event = find(eventId);
        AvailabilityInterval slot = chosen.slot();
        // Checks the status first, so a cancelled event is reported as such rather than as a bad room.
        Event scheduled = event.schedule(chosen.roomId(), slot);
        Room room = rooms.findAll().stream()
                .filter(r -> r.id().equals(chosen.roomId()))
                .findFirst()
                .orElseThrow(() -> new ValidationException("No room with ID " + chosen.roomId() + "."));
        if (!slots(event.details()).contains(slot)) {
            throw new ValidationException(slot.date() + " " + slot.start() + "-" + slot.end()
                    + " is not a possible time for event " + event.id() + ".");
        }

        Schedule schedule = snapshot();
        Optional<String> roomProblem = roomFailure(event, room, slot, schedule);
        if (roomProblem.isPresent()) {
            throw new ValidationException("That suggestion is no longer valid: " + roomProblem.get() + ".");
        }
        int eligible = explain(event, room, slot, schedule).eligibleCount();
        int minimum = event.details().minimumAttendance();
        if (eligible < minimum) {
            throw new ValidationException("That suggestion is no longer valid: only " + eligible + " of "
                    + event.details().inviteeIds().size() + " invitees can attend, fewer than the minimum of "
                    + minimum + ".");
        }
        history.run(SaveRecordCommand.replace("Schedule event " + event.id() + " " + event.details().title()
                + " in " + room.id() + " on " + slot.date() + " " + slot.start() + "-" + slot.end(),
                event, scheduled, events::save));
        return scheduled;
    }

    /**
     * Cancels a scheduled event, releasing its room and time. The record and every response
     * are kept, and a cancelled event can never be scheduled again. The caller is responsible
     * for asking the organizer to confirm first.
     *
     * @param eventId ID of the event, ignoring surrounding whitespace
     * @return the stored, cancelled event
     * @throws ValidationException if the event is unknown or not SCHEDULED; nothing is changed
     */
    public Event cancel(String eventId) {
        Event event = find(eventId);
        Event cancelled = event.cancel();
        history.run(SaveRecordCommand.replace("Cancel event " + event.id() + " " + event.details().title(),
                event, cancelled, events::save));
        return cancelled;
    }

    /**
     * Records an invitee's attendance response for a scheduled event.
     * Acceptance requires the event's room to be open for its whole time (CR-01), full availability,
     * and no overlapping accepted events. Other responses are allowed even while the room is closed.
     * The change goes through the history, so it can be undone; recording the response the
     * invitee already has changes nothing and is not recorded.
     *
     * @param eventId   ID of the event
     * @param studentId ID of the responding invitee
     * @param response  the new attendance response
     * @return the stored, updated event
     * @throws ValidationException if the response is invalid
     */
    public Event recordResponse(String eventId, String studentId,
                                AttendanceResponse response) {
        Event event = find(eventId);
        String trimmed = studentId == null ? "" : studentId.trim();

        Event updated = event.withResponse(trimmed, response);

        if (response == AttendanceResponse.ACCEPTED) {
            Schedule schedule = snapshotExcluding(event.id());

            List<AvailabilityInterval> closed = schedule.closuresOverlapping(event.roomId(), event.slot());
            if (!closed.isEmpty()) {
                throw new ValidationException("Cannot accept event " + event.id() + ": " + event.roomId()
                        + " is closed " + RoomOpenRule.times(closed) + " on " + event.slot().date() + ".");
            }

            for (InviteeRule rule : INVITEE_RULES) {
                Optional<String> problem = rule.check(
                        trimmed, event.slot(), schedule);

                if (problem.isPresent()) {
                    throw new ValidationException(
                            "Cannot accept event " + event.id() + ": "
                                    + problem.get() + ".");
                }
            }
        }

        if (!updated.equals(event)) {
            history.run(SaveRecordCommand.replace("Record " + response + " for student " + trimmed
                    + " on event " + event.id() + " " + event.details().title(), event, updated, events::save));
        }
        return updated;
    }

    /**
     * Counts the invitees currently eligible to attend a scheduled event.
     * Eligibility is independent of their attendance responses.
     *
     * @param eventId ID of the scheduled event
     * @return the number of eligible invitees
     * @throws ValidationException if the event is unknown or not scheduled
     */
    public int eligibleCount(String eventId) {
        Event event = find(eventId);

        if (event.status() != EventStatus.SCHEDULED) {
            throw new ValidationException(
                    "Only SCHEDULED events have an eligible count; event "
                            + event.id() + " is " + event.status() + ".");
        }

        Schedule schedule = snapshotExcluding(event.id());

        return (int) event.details().inviteeIds().stream()
                .filter(studentId -> INVITEE_RULES.stream()
                        .allMatch(rule -> rule.check(
                                studentId, event.slot(), schedule).isEmpty()))
                .count();
    }

    /**
     * The closures that make a scheduled event need a replan: those of its room that overlap its time.
     *
     * @param eventId ID of the event, ignoring surrounding whitespace
     * @return the overlapping closures, sorted; empty if the event is not SCHEDULED or its room is open
     * @throws ValidationException if no event has the ID
     */
    public List<AvailabilityInterval> closuresAffecting(String eventId) {
        Event event = find(eventId);
        if (event.status() != EventStatus.SCHEDULED) {
            return List.of();
        }
        return snapshot().closuresOverlapping(event.roomId(), event.slot());
    }

    /**
     * Whether a scheduled event is flagged NEEDS_REPLAN because its room is closed during its time.
     * The status stays SCHEDULED, and the event keeps its room and its invitees' commitments.
     *
     * @param eventId ID of the event, ignoring surrounding whitespace
     * @return true if at least one closure overlaps the event's room and time
     * @throws ValidationException if no event has the ID
     */
    public boolean needsReplan(String eventId) {
        return !closuresAffecting(eventId).isEmpty();
    }

    /**
     * Every scheduled event flagged NEEDS_REPLAN under the current closures.
     *
     * @return the flagged events, in stored order
     */
    public List<Event> flaggedEvents() {
        Schedule schedule = snapshot();
        return schedule.events().stream()
                .filter(e -> e.status() == EventStatus.SCHEDULED
                        && !schedule.closuresOverlapping(e.roomId(), e.slot()).isEmpty())
                .toList();
    }

    /**
     * Looks up an event, ignoring surrounding whitespace in the ID.
     *
     * @param eventId the event ID as entered
     * @return the event
     * @throws ValidationException if no event has the ID
     */
    private Event find(String eventId) {
        String trimmed = eventId == null ? "" : eventId.trim();
        return events.findById(trimmed)
                .orElseThrow(() -> new ValidationException("No event with ID " + trimmed + "."));
    }

    /**
     * Takes a read-only snapshot of the current events, availability and closures for the rules to check.
     *
     * @return the snapshot
     */
    private Schedule snapshot() {
        return new Schedule(events.findAll(),
                availability.findAll().stream().collect(Collectors.toMap(Availability::studentId, Function.identity())),
                closures.findAll().stream().collect(Collectors.toMap(RoomClosures::roomId, Function.identity())));
    }

    /**
     * Takes a scheduling snapshot excluding the specified event,
     * so an event cannot conflict with itself.
     *
     * @param eventId the event to exclude
     * @return the scheduling snapshot
     */
    private Schedule snapshotExcluding(String eventId) {
        Schedule current = snapshot();

        return new Schedule(
                current.events().stream()
                        .filter(event -> !event.id().equals(eventId))
                        .toList(),
                current.availability(), current.closures());
    }

    /**
     * Every candidate time: each 30-minute start in the date window whose end is within opening hours.
     *
     * @param details the event's planning fields
     * @return the slots, in date and time order
     */
    private static List<AvailabilityInterval> slots(EventDetails details) {
        List<AvailabilityInterval> slots = new ArrayList<>();
        LocalTime lastStart = AvailabilityInterval.CLOSES.minusMinutes(details.durationMinutes());
        for (LocalDate day = details.firstDay(); !day.isAfter(details.lastDay()); day = day.plusDays(1)) {
            for (LocalTime start = AvailabilityInterval.OPENS; !start.isAfter(lastStart);
                    start = start.plusMinutes(AvailabilityInterval.SLOT_MINUTES)) {
                slots.add(new AvailabilityInterval(day, start, start.plusMinutes(details.durationMinutes())));
            }
        }
        return slots;
    }

    /**
     * The first room rule that rejects the room at this time, in rule order.
     *
     * @param event    the event being planned
     * @param room     the candidate room
     * @param slot     the candidate time
     * @param schedule what is already planned
     * @return that rule's reason, or empty if every room rule passes
     */
    private static Optional<String> roomFailure(Event event, Room room, AvailabilityInterval slot, Schedule schedule) {
        return ROOM_RULES.stream()
                .map(rule -> rule.check(event, room, slot, schedule))
                .flatMap(Optional::stream)
                .findFirst();
    }

    /**
     * Sorts the invitees into eligible and ineligible for a candidate. An ineligible invitee's
     * reason lists every rule they fail, separated by semicolons.
     *
     * @param event    the event being planned
     * @param room     the candidate room, which passed every room rule
     * @param slot     the candidate time
     * @param schedule what is already planned
     * @return the candidate with its eligible invitees and reasons
     */
    private static Suggestion explain(Event event, Room room, AvailabilityInterval slot, Schedule schedule) {
        List<String> eligible = new ArrayList<>();
        Map<String, String> reasons = new LinkedHashMap<>();
        for (String invitee : event.details().inviteeIds()) {
            List<String> failures = INVITEE_RULES.stream()
                    .map(rule -> rule.check(invitee, slot, schedule))
                    .flatMap(Optional::stream)
                    .toList();
            if (failures.isEmpty()) {
                eligible.add(invitee);
            } else {
                reasons.put(invitee, String.join("; ", failures));
            }
        }
        return new Suggestion(room.id(), slot, eligible, reasons);
    }
}
