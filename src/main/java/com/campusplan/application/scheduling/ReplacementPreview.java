
/*
 * ReplacementPreview.java
 *
 * Read-only preview of the consequences of replacing
 * a scheduled event's current reservation (CR-02).
 */
package com.campusplan.application.scheduling;

import com.campusplan.domain.Event;
import com.campusplan.domain.AttendanceResponse;

import java.util.List;
import java.util.Map;

/**
 * Describes a proposed replacement before confirmation.
 *
 * @param original the original scheduled event
 * @param proposed the proposed replacement suggestion
 * @param losingEligibility students eligible under the original
 *                          plan but not under the proposed plan
 * @param responsesToReset existing responses that would change
 *                         to PENDING upon confirmation
 */
public record ReplacementPreview(
        Event original,
        Suggestion proposed,
        List<String> losingEligibility,
        Map<String, AttendanceResponse> responsesToReset) {

    public ReplacementPreview {
        losingEligibility = List.copyOf(losingEligibility);
        responsesToReset = Map.copyOf(responsesToReset);
    }

    /**
     * Determines whether the replacement changes the event's date or time.
     *
     * @return true if the date or time changes
     */
    public boolean timeChanged() {
        return !original.slot().equals(proposed.slot());
    }
}
