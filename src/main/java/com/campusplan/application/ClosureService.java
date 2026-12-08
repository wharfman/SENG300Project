/*
 * ClosureService.java
 *
 * Application-layer service for the room closure workflows (CR-01): add, remove and
 * list closures, and find the scheduled events a closure affects.
 */
package com.campusplan.application;

import com.campusplan.application.command.CommandHistory;
import com.campusplan.application.command.SaveRecordCommand;
import com.campusplan.domain.AvailabilityInterval;
import com.campusplan.domain.Event;
import com.campusplan.domain.EventStatus;
import com.campusplan.domain.Room;
import com.campusplan.domain.RoomClosures;
import com.campusplan.domain.ValidationException;
import com.campusplan.persistence.ClosureRepository;
import com.campusplan.persistence.EventRepository;
import com.campusplan.persistence.RoomRepository;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Room closure operations used by the user interface. Interval rules are checked by
 * {@link AvailabilityInterval} and the duplicate and removal rules by {@link RoomClosures}; this class
 * adds the check that the room exists. A rejected operation leaves storage unchanged. Every change goes
 * through a {@link CommandHistory}, so it can be undone and redone (FR-08).
 *
 * <p>Closures never change events. Their effect on scheduling, acceptance and the NEEDS_REPLAN flag is
 * applied by {@link com.campusplan.application.scheduling.SchedulingService}.
 */
public class ClosureService {

    /** Where closures are stored. */
    private final ClosureRepository repository;

    /** The room catalogue, to check a room exists. */
    private final RoomRepository rooms;

    /** Where events are stored, to find the events a closure affects. */
    private final EventRepository events;

    /** Runs every change so it can be undone and redone. */
    private final CommandHistory history;

    /**
     * Creates a service over the given storage that records its changes in a shared history.
     *
     * @param repository closure storage
     * @param rooms      the room catalogue
     * @param events     event storage
     * @param history    undo and redo history shared by every service in the session
     */
    public ClosureService(ClosureRepository repository, RoomRepository rooms, EventRepository events,
                          CommandHistory history) {
        this.repository = repository;
        this.rooms = rooms;
        this.events = events;
        this.history = history;
    }

    /**
     * Closes a room for a time. Overlapping closures of the same room are kept separately.
     *
     * @param roomId the room ID as entered
     * @param date   date of the closure
     * @param start  start time
     * @param end    end time
     * @return the stored closure
     * @throws ValidationException if no room has the ID, the interval is invalid, or exactly this closure exists
     */
    public AvailabilityInterval add(String roomId, LocalDate date, LocalTime start, LocalTime end) {
        String id = room(roomId).id();
        AvailabilityInterval closure = new AvailabilityInterval(date, start, end);
        Optional<RoomClosures> stored = repository.findByRoomId(id);
        RoomClosures updated = stored.orElseGet(() -> RoomClosures.empty(id)).with(closure);
        String description = "Close " + id + " on " + describe(closure);
        if (stored.isEmpty()) {
            history.run(SaveRecordCommand.create(description, updated, repository::save,
                    c -> repository.delete(c.roomId())));
        } else {
            history.run(SaveRecordCommand.replace(description, stored.get(), updated, repository::save));
        }
        return closure;
    }

    /**
     * Removes exactly one closure. Other closures of the room, even overlapping ones, stay.
     *
     * @param roomId the room ID as entered
     * @param date   date of the closure
     * @param start  start time it was added with
     * @param end    end time it was added with
     * @return the removed closure
     * @throws ValidationException if no room has the ID, the interval is invalid, or the room has no such closure
     */
    public AvailabilityInterval remove(String roomId, LocalDate date, LocalTime start, LocalTime end) {
        String id = room(roomId).id();
        AvailabilityInterval closure = new AvailabilityInterval(date, start, end);
        RoomClosures stored = repository.findByRoomId(id).orElseGet(() -> RoomClosures.empty(id));
        RoomClosures updated = stored.without(closure);
        history.run(SaveRecordCommand.replace("Reopen " + id + " on " + describe(closure), stored, updated,
                repository::save));
        return closure;
    }

    /**
     * Every room's closures.
     *
     * @return closures by room ID, each room's sorted by date, start and end; rooms with none are left out
     */
    public List<RoomClosures> list() {
        return repository.findAll().stream()
                .filter(c -> !c.intervals().isEmpty())
                .sorted(Comparator.comparing(RoomClosures::roomId))
                .toList();
    }

    /**
     * The SCHEDULED events in a room whose time overlaps a closure, whether or not the closure is stored.
     *
     * @param roomId  ID of the room
     * @param closure the closed time
     * @return the affected events, in stored order
     */
    public List<Event> affectedEvents(String roomId, AvailabilityInterval closure) {
        return events.findAll().stream()
                .filter(e -> e.status() == EventStatus.SCHEDULED && e.roomId().equals(roomId)
                        && e.slot().overlaps(closure))
                .toList();
    }

    /**
     * Looks up a room, ignoring surrounding whitespace in the ID.
     *
     * @param roomId the room ID as entered
     * @return the room
     * @throws ValidationException if no room has the ID
     */
    public Room room(String roomId) {
        String trimmed = roomId == null ? "" : roomId.trim();
        return rooms.findAll().stream()
                .filter(r -> r.id().equals(trimmed))
                .findFirst()
                .orElseThrow(() -> new ValidationException("No room with ID " + trimmed + "."));
    }

    /**
     * Formats a closure as {@code 2026-11-02 14:00-16:00}.
     *
     * @param closure the closure
     * @return the display text
     */
    private static String describe(AvailabilityInterval closure) {
        return closure.date() + " " + closure.start() + "-" + closure.end();
    }
}
