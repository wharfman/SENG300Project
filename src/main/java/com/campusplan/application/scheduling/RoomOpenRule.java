/*
 * RoomOpenRule.java
 *
 * Application-layer room rule: the room must have no closure overlapping the candidate time.
 */
package com.campusplan.application.scheduling;

import com.campusplan.domain.AvailabilityInterval;
import com.campusplan.domain.Event;
import com.campusplan.domain.Room;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Fails a room that is closed at any minute of the candidate time (CR-01). Overlapping closures act as their
 * union, so every closure that overlaps is named. A time that only touches a closure passes.
 */
public class RoomOpenRule implements RoomRule {

    /** {@inheritDoc} */
    @Override
    public Optional<String> check(Event event, Room room, AvailabilityInterval slot, Schedule schedule) {
        List<AvailabilityInterval> closed = schedule.closuresOverlapping(room.id(), slot);
        return closed.isEmpty() ? Optional.empty() : Optional.of("room closed " + times(closed));
    }

    /**
     * Formats closure times for messages, such as {@code 14:00-16:00, 15:00-17:00}.
     *
     * @param closures closures on one date
     * @return their start and end times, in order
     */
    static String times(List<AvailabilityInterval> closures) {
        return closures.stream().map(c -> c.start() + "-" + c.end()).collect(Collectors.joining(", "));
    }
}
