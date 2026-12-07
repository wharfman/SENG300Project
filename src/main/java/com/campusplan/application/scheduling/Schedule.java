/*
 * Schedule.java
 *
 * Application-layer snapshot of the existing events, availability and room closures
 * that the scheduling rules check each candidate against.
 */
package com.campusplan.application.scheduling;

import com.campusplan.domain.Availability;
import com.campusplan.domain.AvailabilityInterval;
import com.campusplan.domain.Event;
import com.campusplan.domain.EventStatus;
import com.campusplan.domain.RoomClosures;

import java.util.List;
import java.util.Map;

/**
 * What is already planned when suggestions are generated. Read-only: rules look things up
 * here and never change it.
 *
 * @param events       every stored event, in any status
 * @param availability each student's free time, keyed by student ID
 * @param closures     each room's closures, keyed by room ID
 */
public record Schedule(List<Event> events, Map<String, Availability> availability, Map<String, RoomClosures> closures) {

    /** Copies every collection so the snapshot cannot change under the rules. */
    public Schedule {
        events = List.copyOf(events);
        availability = Map.copyOf(availability);
        closures = Map.copyOf(closures);
    }

    /**
     * A snapshot with no room closures.
     *
     * @param events       every stored event, in any status
     * @param availability each student's free time, keyed by student ID
     */
    public Schedule(List<Event> events, Map<String, Availability> availability) {
        this(events, availability, Map.of());
    }

    /**
     * A student's free time. A student with nothing recorded is never available.
     *
     * @param studentId ID of the student
     * @return their availability, empty if none is recorded
     */
    public Availability availabilityOf(String studentId) {
        return availability.getOrDefault(studentId, Availability.empty(studentId));
    }

    /**
     * The closures of a room that share at least one minute with the slot. Adjacent closures do not count.
     *
     * @param roomId ID of the room
     * @param slot   the time to check
     * @return the overlapping closures, sorted; empty if the room is open for the whole slot
     */
    public List<AvailabilityInterval> closuresOverlapping(String roomId, AvailabilityInterval slot) {
        RoomClosures room = closures.get(roomId);
        return room == null ? List.of() : room.overlapping(slot);
    }

    /**
     * SCHEDULED events whose time shares at least one minute with the slot. Adjacent events
     * do not overlap, and only SCHEDULED events have a time.
     *
     * @param slot the candidate time
     * @return the overlapping scheduled events, in stored order
     */
    public List<Event> scheduledOverlapping(AvailabilityInterval slot) {
        return events.stream()
                .filter(e -> e.status() == EventStatus.SCHEDULED && e.slot().overlaps(slot))
                .toList();
    }
}
