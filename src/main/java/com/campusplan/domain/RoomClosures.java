/*
 * RoomClosures.java
 *
 * Domain model for every time one room is closed, with the rules that exact
 * duplicates are rejected and overlapping closures are kept separately.
 */
package com.campusplan.domain;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/**
 * The times a room is closed (CR-01). Each closure follows the availability rules
 * ({@link AvailabilityInterval}). Unlike {@link Availability}, overlapping closures are not merged:
 * each one is kept so it can be removed on its own, and together they block the union of their times.
 *
 * <p>Instances are immutable; adding or removing a closure returns a new instance.
 *
 * @param roomId    ID of the closed room, never blank
 * @param intervals the closures, sorted by date, start and end, with no exact duplicates
 */
public record RoomClosures(String roomId, List<AvailabilityInterval> intervals) {

    /**
     * Validates the room ID and sorts the closures.
     *
     * @throws ValidationException if the room ID is blank or the same closure appears twice
     */
    public RoomClosures {
        if (roomId == null || roomId.isBlank()) {
            throw new ValidationException("Room ID is required.");
        }
        intervals = intervals == null ? List.of() : intervals.stream().sorted().toList();
        if (new HashSet<>(intervals).size() != intervals.size()) {
            throw new ValidationException("Room " + roomId + " has the same closure more than once.");
        }
    }

    /**
     * Creates closures for a room that is never closed.
     *
     * @param roomId ID of the room
     * @return closures with no intervals
     */
    public static RoomClosures empty(String roomId) {
        return new RoomClosures(roomId, List.of());
    }

    /**
     * Returns a copy with the given closure added. Overlapping closures are kept separately.
     *
     * @param closure the time the room is closed
     * @return the updated closures
     * @throws ValidationException if exactly this closure already exists
     */
    public RoomClosures with(AvailabilityInterval closure) {
        if (intervals.contains(closure)) {
            throw new ValidationException(roomId + " is already closed on " + describe(closure) + ".");
        }
        List<AvailabilityInterval> added = new ArrayList<>(intervals);
        added.add(closure);
        return new RoomClosures(roomId, added);
    }

    /**
     * Returns a copy with exactly the given closure removed. Other closures, even overlapping ones, stay.
     *
     * @param closure the closure to remove, with the same date and times it was added with
     * @return the updated closures
     * @throws ValidationException if no closure has exactly these values
     */
    public RoomClosures without(AvailabilityInterval closure) {
        if (!intervals.contains(closure)) {
            throw new ValidationException(roomId + " has no closure on " + describe(closure) + ".");
        }
        List<AvailabilityInterval> remaining = new ArrayList<>(intervals);
        remaining.remove(closure);
        return new RoomClosures(roomId, remaining);
    }

    /**
     * The closures that share at least one minute with the given time. Adjacent closures do not count.
     *
     * @param slot the time to check
     * @return the overlapping closures, sorted; empty if the room is open for the whole slot
     */
    public List<AvailabilityInterval> overlapping(AvailabilityInterval slot) {
        return intervals.stream().filter(slot::overlaps).toList();
    }

    /**
     * Formats a closure for messages, such as {@code 2026-11-02 14:00-16:00}.
     *
     * @param closure the closure to describe
     * @return the date and times
     */
    private static String describe(AvailabilityInterval closure) {
        return closure.date() + " " + closure.start() + "-" + closure.end();
    }
}
