/*
 * Event.java
 *
 * Domain model for an event: its planning details, status, and one attendance
 * response per invitee.
 */
package com.campusplan.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.ArrayList;
import java.util.List;

/**
 * An event being planned. Every invitee has exactly one response, listed in invitee order.
 * Only a {@link EventStatus#DRAFT} can have its details edited.
 *
 * <p>Instances are immutable; editing an event means creating a new instance with the same ID.
 * A {@link EventStatus#SCHEDULED} event has a room and a time; no other status has either.
 *
 * @param id        generated identifier, never blank
 * @param details   the planning fields
 * @param status    where the event is in its life cycle
 * @param responses each invitee's reply, keyed by student ID
 * @param roomId    reserved room, set only when SCHEDULED, otherwise null
 * @param slot      reserved date and time, set only when SCHEDULED, otherwise null
 * @param history   previous reservations and responses, in rescheduling order
 */
public record Event(String id, EventDetails details, EventStatus status, Map<String, AttendanceResponse> responses, String roomId, AvailabilityInterval slot, List<ReschedulingHistoryEntry> history) {

    /**
     * Creates an event with no rescheduling history.
     *
     * @param id        generated identifier, never blank
     * @param details   the planning fields
     * @param status    where the event is in its life cycle
     * @param responses each invitee's reply, keyed by student ID
     * @param roomId    reserved room, set only when SCHEDULED
     * @param slot      reserved date and time, set only when SCHEDULED
     * @throws ValidationException if a field is missing, the responses do not match the invitees,
     *                             or the room and time do not match the status
     */
    public Event(String id, EventDetails details, EventStatus status, Map<String, AttendanceResponse> responses, String roomId, AvailabilityInterval slot) {
        this(id, details, status, responses, roomId, slot, List.of());
    }

    /**
     * Creates an event with no room, time or rescheduling history,
     * for any status other than SCHEDULED.
     *
     * @param id        generated identifier, never blank
     * @param details   the planning fields
     * @param status    where the event is in its life cycle
     * @param responses each invitee's reply, keyed by student ID
     * @throws ValidationException if a field is missing, the responses do not match the invitees,
     *                             or the status is SCHEDULED
     */
    public Event(String id, EventDetails details, EventStatus status, Map<String, AttendanceResponse> responses) {
        this(id, details, status, responses, null, null, List.of());
    }

    /**
     * Validates every field and checks that responses match the invitees exactly.
     *
     * @throws ValidationException if a field is missing, the responses do not match the invitees,
     *                             or the room and time do not match the status
     */
    public Event {
        if (id == null || id.isBlank()) {
            throw new ValidationException("Event ID is required.");
        }
        if (details == null || status == null || responses == null) {
            throw new ValidationException("Event details, status, and responses are required.");
        }
        if (!responses.keySet().equals(Set.copyOf(details.inviteeIds()))
                // Not containsValue(null): immutable maps such as Map.of throw on a null argument.
                || responses.values().stream().anyMatch(Objects::isNull)) {
            throw new ValidationException("Event " + id + " must have exactly one response per invitee.");
        }
        if (status == EventStatus.SCHEDULED && (roomId == null || roomId.isBlank() || slot == null)) {
            throw new ValidationException("Scheduled event " + id + " needs a room and a time.");
        }
        if (status != EventStatus.SCHEDULED && (roomId != null || slot != null)) {
            throw new ValidationException("Only SCHEDULED events have a room and time; event " + id + " is " + status + ".");
        }
        // Copy in invitee order so listings follow the order the organizer entered.
        Map<String, AttendanceResponse> ordered = new LinkedHashMap<>();
        for (String invitee : details.inviteeIds()) {
            ordered.put(invitee, responses.get(invitee));
        }
        responses = Collections.unmodifiableMap(ordered);

        if (history == null || history.stream().anyMatch(Objects::isNull)) {
            throw new ValidationException("Event history must be valid.");
        }

        for (ReschedulingHistoryEntry entry : history) {
            if (!entry.responses().keySet().equals(Set.copyOf(details.inviteeIds()))) {
                throw new ValidationException(
                        "Historical responses must match the event invitees.");
            }
        }

        history = List.copyOf(history);
    }

    /**
     * Creates a new draft where every invitee's response is PENDING.
     *
     * @param id      the event ID
     * @param details the planning fields
     * @return the draft event
     * @throws ValidationException if the ID is blank or the details are missing
     */
    public static Event draft(String id, EventDetails details) {
        if (details == null) {
            throw new ValidationException("Event details are required.");
        }
        return new Event(id, details, EventStatus.DRAFT, pending(details));
    }

    /**
     * Returns a copy of this draft with new planning fields. Invitees who stay keep their
     * response, new invitees start PENDING, and removed invitees lose theirs.
     *
     * @param newDetails the replacement planning fields
     * @return the edited draft, with the same ID
     * @throws ValidationException if this event is not a draft or the details are missing
     */
    public Event withDetails(EventDetails newDetails) {
        if (status != EventStatus.DRAFT) {
            throw new ValidationException("Only DRAFT events can be edited; event " + id + " is " + status + ".");
        }
        if (newDetails == null) {
            throw new ValidationException("Event details are required.");
        }
        Map<String, AttendanceResponse> kept = pending(newDetails);
        kept.replaceAll((invitee, pending) -> responses.getOrDefault(invitee, pending));
        return new Event(id, newDetails, status, kept, null, null, history);
    }

    /**
     * Returns a copy of this draft as SCHEDULED in the given room and time. Responses are kept
     * as they are; nobody is accepted automatically.
     *
     * @param room    ID of the room to reserve
     * @param time    the date and time to reserve
     * @return the scheduled event, with the same ID
     * @throws ValidationException if this event is not a draft, or the room or time is missing
     */
    public Event schedule(String room, AvailabilityInterval time) {
        if (status == EventStatus.CANCELLED) {
            throw new ValidationException("Event " + id + " is CANCELLED and cannot be scheduled again.");
        }
        if (status != EventStatus.DRAFT) {
            throw new ValidationException("Only DRAFT events can be scheduled; event " + id + " is " + status + ".");
        }
        return new Event(id, details, EventStatus.SCHEDULED, responses, room, time, history);
    }

    /**
     * Returns a copy of this scheduled event as CANCELLED. The room and time are released;
     * the planning fields and every response are kept.
     *
     * @return the cancelled event, with the same ID
     * @throws ValidationException if this event is not SCHEDULED
     */
    public Event cancel() {
        if (status != EventStatus.SCHEDULED) {
            throw new ValidationException("Only SCHEDULED events can be cancelled; event " + id + " is " + status + ".");
        }
        return new Event(id, details, EventStatus.CANCELLED, responses, null, null, history);
    }

    /**
     * Returns a copy of this scheduled event with an updated attendance response.
     * All other responses and event details are preserved.
     *
     * @param studentId the invitee whose response is being updated
     * @param response  the new attendance response
     * @return the updated event, with the same ID
     * @throws ValidationException if the event is not scheduled,
     *                             the student is not an invitee,
     *                             or the response is missing
     */
    public Event withResponse(String studentId, AttendanceResponse response) {
        if (status != EventStatus.SCHEDULED) {
            throw new ValidationException(
                    "Only SCHEDULED events can have responses updated; event "
                            + id + " is " + status + ".");
        }

        if (studentId == null || !responses.containsKey(studentId)) {
            throw new ValidationException(
                    "Student " + studentId + " is not an invitee of event " + id + ".");
        }

        if (response == null) {
            throw new ValidationException("Attendance response is required.");
        }

        Map<String, AttendanceResponse> updated = new LinkedHashMap<>(responses);
        updated.put(studentId, response);

        return new Event(id, details, status, updated, roomId, slot, history);
    }

    /**
     * Builds a PENDING response for every invitee.
     *
     * @param details the planning fields
     * @return responses keyed by invitee ID
     */
    private static Map<String, AttendanceResponse> pending(EventDetails details) {
        Map<String, AttendanceResponse> responses = new LinkedHashMap<>();
        details.inviteeIds().forEach(invitee -> responses.put(invitee, AttendanceResponse.PENDING));
        return responses;
    }


    /**
     * Returns a replacement plan while preserving the previous
     * reservation and responses in rescheduling history.
     *
     * @param room the replacement room
     * @param time the replacement date and time
     * @return the rescheduled event
     */
    public Event reschedule(String room, AvailabilityInterval time) {
        if (status != EventStatus.SCHEDULED) {
            throw new ValidationException(
                    "Only SCHEDULED events can be rescheduled.");
        }

        if (room == null || room.isBlank() || time == null) {
            throw new ValidationException(
                    "A replacement room and time are required.");
        }

        if (roomId.equals(room) && slot.equals(time)) {
            throw new ValidationException(
                    "The replacement must differ from the current plan.");
        }

        List<ReschedulingHistoryEntry> updatedHistory =
                new ArrayList<>(history);

        updatedHistory.add(
                new ReschedulingHistoryEntry(roomId, slot, responses));

        Map<String, AttendanceResponse> updatedResponses =
                slot.equals(time) ? responses : pending(details);

        return new Event(id, details, EventStatus.SCHEDULED,
                updatedResponses, room, time, updatedHistory);
    }

}
