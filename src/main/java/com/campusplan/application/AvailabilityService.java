/*
 * AvailabilityService.java
 *
 * Application-layer service for the availability workflows: add, remove, and view
 * a student's free time, and check whether a student is free for an event.
 */
package com.campusplan.application;

import com.campusplan.application.command.CommandHistory;
import com.campusplan.application.command.SaveRecordCommand;
import com.campusplan.domain.AttendanceResponse;
import com.campusplan.domain.Availability;
import com.campusplan.domain.AvailabilityInterval;
import com.campusplan.domain.EventStatus;
import com.campusplan.domain.ValidationException;
import com.campusplan.persistence.AvailabilityRepository;
import com.campusplan.persistence.EventRepository;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

/**
 * Availability operations used by the user interface. Interval rules are checked by
 * {@link AvailabilityInterval} and merging by {@link Availability}; this class adds the check
 * that the student exists. A rejected operation leaves storage unchanged. Every change goes
 * through a {@link CommandHistory}, so it can be undone and redone (FR-08); adding time that is
 * already covered changes nothing and is not recorded.
 *
 * <p>Availability removals that would invalidate accepted attendance
 * commitments are rejected before storage is updated.
 */
public class AvailabilityService {

    /** Where availability is stored. */
    private final AvailabilityRepository repository;

    /** Used to check that a student exists before their availability is touched. */
    private final StudentService students;

    /** Used to check accepted attendance commitments before removing availability. */
    private final EventRepository events;

    /** Runs every change so it can be undone and redone. */
    private final CommandHistory history;

    /**
     * Creates a service over the given storage.
     *
     * @param repository availability storage
     * @param students   student lookup
     * @param events     event storage
     */
    public AvailabilityService(AvailabilityRepository repository, StudentService students,
                               EventRepository events) {
        this(repository, students, events, new CommandHistory());
    }

    /**
     * Creates a service over the given storage that records its changes in a shared history.
     *
     * @param repository availability storage
     * @param students   student lookup
     * @param events     event storage
     * @param history    undo and redo history shared by every service in the session
     */
    public AvailabilityService(AvailabilityRepository repository, StudentService students,
                               EventRepository events, CommandHistory history) {
        this.repository = repository;
        this.students = students;
        this.events = events;
        this.history = history;
    }

    /**
     * Adds free time for a student, merging it with any overlapping or adjacent interval.
     *
     * @param studentId the student ID as entered
     * @param date      date of the free time
     * @param start     start time
     * @param end       end time
     * @return the student's stored availability after the change
     * @throws ValidationException if no student has the ID or the interval is invalid
     */
    public List<AvailabilityInterval> add(String studentId, LocalDate date, LocalTime start, LocalTime end) {
        String id = students.get(studentId).id();
        AvailabilityInterval interval = new AvailabilityInterval(date, start, end);
        Optional<Availability> stored = repository.findByStudentId(id);
        Availability updated = stored.orElseGet(() -> Availability.empty(id)).with(interval);
        store("Add availability for " + id + " on " + describe(interval), stored, updated);
        return updated.intervals();
    }

    /**
     * Removes free time for a student, trimming or splitting any interval it overlaps.
     *
     * @param studentId the student ID as entered
     * @param date      date of the time to remove
     * @param start     start time
     * @param end       end time
     * @return the student's stored availability after the change
     * @throws ValidationException if no student has the ID, the interval is invalid,
     *                             or the student has no availability overlapping it
     */
    public List<AvailabilityInterval> remove(String studentId, LocalDate date, LocalTime start, LocalTime end) {
        String id = students.get(studentId).id();
        AvailabilityInterval removed = new AvailabilityInterval(date, start, end);
        Optional<Availability> stored = repository.findByStudentId(id);
        Availability updated = stored.orElseGet(() -> Availability.empty(id)).without(removed);

        List<String> conflicts = events.findAll().stream()
                .filter(event -> event.status() == EventStatus.SCHEDULED)
                .filter(event -> event.responses().get(id) == AttendanceResponse.ACCEPTED)
                .filter(event -> event.slot().overlaps(removed))
                .filter(event -> !updated.isAvailable(
                        event.slot().date(),
                        event.slot().start(),
                        event.slot().end()))
                .map(event -> event.id())
                .sorted()
                .toList();

        if (!conflicts.isEmpty()) {
            throw new ValidationException(
                    "Cannot remove availability for student "
                            + id
                            + "; conflicts with accepted events: "
                            + String.join(", ", conflicts) + ".");
        }

        store("Remove availability for " + id + " on " + describe(removed), stored, updated);
        return updated.intervals();
    }

    /**
     * Returns a student's free time.
     *
     * @param studentId the student ID as entered
     * @return the merged intervals, sorted by date and start; empty if none were entered
     * @throws ValidationException if no student has the ID
     */
    public List<AvailabilityInterval> get(String studentId) {
        return current(studentId).intervals();
    }

    /**
     * Whether a student is free for the whole of an event's time.
     *
     * @param studentId the student ID as entered
     * @param date      date of the event
     * @param start     start of the event
     * @param end       end of the event
     * @return true if one interval covers the complete range
     * @throws ValidationException if no student has the ID
     */
    public boolean isAvailable(String studentId, LocalDate date, LocalTime start, LocalTime end) {
        return current(studentId).isAvailable(date, start, end);
    }

    /**
     * Saves a student's new availability through the history, unless nothing changed.
     *
     * @param description what the change does
     * @param stored      the availability stored before the change, if any
     * @param updated     the availability after the change
     */
    private void store(String description, Optional<Availability> stored, Availability updated) {
        if (stored.isEmpty()) {
            if (!updated.intervals().isEmpty()) {
                history.run(SaveRecordCommand.create(description, updated, repository::save,
                        a -> repository.delete(a.studentId())));
            }
        } else if (!stored.get().equals(updated)) {
            history.run(SaveRecordCommand.replace(description, stored.get(), updated, repository::save));
        }
    }

    /**
     * Formats an interval as {@code 2026-11-03 13:00-15:30}.
     *
     * @param interval the interval
     * @return the display text
     */
    private static String describe(AvailabilityInterval interval) {
        return interval.date() + " " + interval.start() + "-" + interval.end();
    }

    /**
     * Looks up the stored availability of an existing student.
     *
     * @param studentId the student ID as entered
     * @return the stored availability, or empty availability if none was stored
     * @throws ValidationException if no student has the ID
     */
    private Availability current(String studentId) {
        String id = students.get(studentId).id();
        return repository.findByStudentId(id).orElseGet(() -> Availability.empty(id));
    }
}
