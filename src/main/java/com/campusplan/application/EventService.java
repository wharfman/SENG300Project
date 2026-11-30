/*
 * EventService.java
 *
 * Application-layer service for the draft event workflows: create, edit, view, and list.
 * Enforces rules that need other records, such as invitees being existing students.
 */
package com.campusplan.application;

import com.campusplan.application.command.CommandHistory;
import com.campusplan.application.command.SaveRecordCommand;
import com.campusplan.domain.Event;
import com.campusplan.domain.EventDetails;
import com.campusplan.domain.ValidationException;
import com.campusplan.persistence.EventRepository;
import com.campusplan.domain.EventStatus;

import java.util.Comparator;
import java.util.List;
import java.time.LocalDate;


/**
 * Event operations used by the user interface. Field rules are checked by {@link EventDetails}
 * and draft rules by {@link Event}; this class adds ID generation and the check that every
 * invitee is an existing student. A rejected operation leaves storage unchanged.
 * Every change goes through a {@link CommandHistory}, so it can be undone and redone (FR-08).
 */
public class EventService {

    /** Where events are stored. */
    private final EventRepository repository;

    /** Used to check that every invitee exists. */
    private final StudentService students;

    /** Runs every change so it can be undone and redone. */
    private final CommandHistory history;

    /**
     * Creates a service over the given storage.
     *
     * @param repository event storage
     * @param students   student lookup
     */
    public EventService(EventRepository repository, StudentService students) {
        this(repository, students, new CommandHistory());
    }

    /**
     * Creates a service over the given storage that records its changes in a shared history.
     *
     * @param repository event storage
     * @param students   student lookup
     * @param history    undo and redo history shared by every service in the session
     */
    public EventService(EventRepository repository, StudentService students, CommandHistory history) {
        this.repository = repository;
        this.students = students;
        this.history = history;
    }

    /**
     * Creates and stores a new draft event with a generated ID and PENDING responses.
     *
     * @param details the planning fields
     * @return the stored draft
     * @throws ValidationException if the details are missing or an invitee is not an existing student
     */
    public Event create(EventDetails details) {
        ensureInviteesExist(details);
        Event event = Event.draft(nextId(), details);
        history.run(SaveRecordCommand.create("Create draft event " + event.id() + " " + details.title(),
                event, repository::save, e -> repository.delete(e.id())));
        return event;
    }

    /**
     * Replaces the planning fields of an existing draft. The ID never changes.
     *
     * @param id      ID of the event to edit
     * @param details the new planning fields
     * @return the stored, updated draft
     * @throws ValidationException if no event has the ID, it is not a draft,
     *                             or an invitee is not an existing student
     */
    public Event edit(String id, EventDetails details) {
        Event existing = get(id);
        ensureInviteesExist(details);
        Event updated = existing.withDetails(details);
        if (!updated.equals(existing)) {
            history.run(SaveRecordCommand.replace("Edit draft event " + updated.id() + " " + details.title(),
                    existing, updated, repository::save));
        }
        return updated;
    }

    /**
     * Looks up an event by ID, ignoring surrounding whitespace.
     *
     * @param id the event ID as entered
     * @return the matching event
     * @throws ValidationException if no event has the ID
     */
    public Event get(String id) {
        String trimmed = id == null ? "" : id.trim();
        return repository.findById(trimmed)
                .orElseThrow(() -> new ValidationException("No event with ID " + trimmed + "."));
    }

    /**
     * Returns every event, ordered by first day of the date window and then by ID.
     *
     * @return all events, sorted
     */
    public List<Event> list() {
        return repository.findAll().stream()
                .sorted(Comparator.comparing((Event e) -> e.details().firstDay()).thenComparing(Event::id))
                .toList();
    }

    /**
    * Returns events matching the selected date and status.
    *
    * @param date date to filter by, or null for all dates
    * @param status status to filter by, or null for all statuses
    * @return matching events, sorted
    */
    public List<Event> list(LocalDate date, EventStatus status) {
        return list().stream()
            .filter(event -> status == null || event.status() == status)
            .filter(event -> date == null || matchesDate(event, date))
            .toList();
    }

    /**
    * Checks whether an event matches the selected date.
    */
    private boolean matchesDate(Event event, LocalDate date) {
        if (event.status() == EventStatus.SCHEDULED) {
            return event.slot().date().equals(date);
        }

        return !date.isBefore(event.details().firstDay())
            && !date.isAfter(event.details().lastDay());
    }

    /**
     * Rejects details that invite a student who does not exist.
     *
     * @param details the planning fields to check
     * @throws ValidationException if the details are missing or an invitee ID is unknown
     */
    private void ensureInviteesExist(EventDetails details) {
        if (details == null) {
            throw new ValidationException("Event details are required.");
        }
        details.inviteeIds().forEach(students::get);
    }

    /**
     * IDs are E001, E002, ...; the next one follows the highest existing number.
     *
     * @return the next unused event ID
     */
    private String nextId() {
        int max = repository.findAll().stream()
                .map(Event::id)
                .filter(id -> id.matches("E\\d+"))
                .mapToInt(id -> Integer.parseInt(id.substring(1)))
                .max()
                .orElse(0);
        return String.format("E%03d", max + 1);
    }
}
