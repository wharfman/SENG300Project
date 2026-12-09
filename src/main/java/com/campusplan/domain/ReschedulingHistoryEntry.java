
/*
 * ReschedulingHistoryEntry.java
 *
 * Read-only snapshot of an event's previous reservation
 * and attendance responses (CR-02).
 */
package com.campusplan.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Stores the previous plan and responses of a rescheduled event.
 *
 * @param roomId    previous reserved room
 * @param slot      previous reserved date and time
 * @param responses previous attendance responses
 */
public record ReschedulingHistoryEntry(
        String roomId,
        AvailabilityInterval slot,
        Map<String, AttendanceResponse> responses) {

    public ReschedulingHistoryEntry {
        if (roomId == null || roomId.isBlank()) {
            throw new ValidationException("Previous room ID is required.");
        }

        if (slot == null || responses == null) {
            throw new ValidationException(
                    "Previous time and responses are required.");
        }

        if (responses.values().stream().anyMatch(Objects::isNull)) {
            throw new ValidationException(
                    "Previous attendance responses cannot be null.");
        }

        responses = Collections.unmodifiableMap(
                new LinkedHashMap<>(responses));
    }
}
