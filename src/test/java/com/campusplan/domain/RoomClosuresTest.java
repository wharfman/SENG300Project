/*
 * RoomClosuresTest.java
 *
 * Unit tests for RoomClosures: rejecting duplicates, keeping overlapping
 * closures separately, removing one closure, and finding the closures that overlap a time.
 */
package com.campusplan.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Duplicate, overlap, removal and lookup rules of the {@link RoomClosures} record (CR-01, AC-14). */
class RoomClosuresTest {

    /** A fixed date so tests only vary the times. */
    private static final LocalDate DAY = LocalDate.of(2026, 11, 2);

    /** Builds an interval on {@link #DAY} from "HH:mm" strings. */
    private static AvailabilityInterval on(String start, String end) {
        return new AvailabilityInterval(DAY, LocalTime.parse(start), LocalTime.parse(end));
    }

    @Test
    @DisplayName("Given a room with no closures, when a closure is added, then it is stored")
    void addsClosure() {
        RoomClosures closures = RoomClosures.empty("R01").with(on("14:00", "16:00"));

        assertEquals(List.of(on("14:00", "16:00")), closures.intervals());
    }

    @Test
    @DisplayName("Given R01 closed 14:00-16:00, when the same closure is added again, then it is rejected and one closure remains")
    void rejectsDuplicateClosure() {
        RoomClosures closures = RoomClosures.empty("R01").with(on("14:00", "16:00"));

        ValidationException error = assertThrows(ValidationException.class, () -> closures.with(on("14:00", "16:00")));

        assertEquals("R01 is already closed on 2026-11-02 14:00-16:00.", error.getMessage());
        assertEquals(List.of(on("14:00", "16:00")), closures.intervals());
    }

    @Test
    @DisplayName("Given R01 closed 14:00-16:00, when 15:00-17:00 is added, then both closures are kept")
    void keepsOverlappingClosuresSeparately() {
        RoomClosures closures = RoomClosures.empty("R01")
                .with(on("15:00", "17:00"))
                .with(on("14:00", "16:00"));

        assertEquals(List.of(on("14:00", "16:00"), on("15:00", "17:00")), closures.intervals());
    }

    @Test
    @DisplayName("Given closures 14:00-16:00 and 15:00-17:00, when a time is checked, then they block their union 14:00-17:00")
    void overlappingClosuresBehaveAsUnion() {
        RoomClosures closures = RoomClosures.empty("R01")
                .with(on("14:00", "16:00"))
                .with(on("15:00", "17:00"));

        assertEquals(List.of(on("14:00", "16:00")), closures.overlapping(on("13:30", "14:30")));
        assertEquals(List.of(on("14:00", "16:00"), on("15:00", "17:00")), closures.overlapping(on("15:00", "16:00")));
        assertEquals(List.of(on("15:00", "17:00")), closures.overlapping(on("16:30", "17:30")));
    }

    @Test
    @DisplayName("Given closures 14:00-16:00 and 16:00-17:00, when a time across 16:00 is checked, then both block it")
    void adjacentClosuresAreKeptAndBlockTogether() {
        RoomClosures closures = RoomClosures.empty("R01")
                .with(on("14:00", "16:00"))
                .with(on("16:00", "17:00"));

        assertEquals(2, closures.intervals().size());
        assertEquals(closures.intervals(), closures.overlapping(on("15:30", "16:30")));
    }

    @Test
    @DisplayName("Given R01 closed 14:00-16:00, when times that only touch it are checked, then they are not blocked")
    void touchingTimesAreNotBlocked() {
        RoomClosures closures = RoomClosures.empty("R01").with(on("14:00", "16:00"));

        assertTrue(closures.overlapping(on("13:00", "14:00")).isEmpty());
        assertTrue(closures.overlapping(on("16:00", "17:00")).isEmpty());
    }

    @Test
    @DisplayName("Given R01 closed on 2026-11-02, when the same times on 2026-11-03 are checked, then they are not blocked")
    void otherDatesAreNotBlocked() {
        RoomClosures closures = RoomClosures.empty("R01").with(on("14:00", "16:00"));

        AvailabilityInterval nextDay = new AvailabilityInterval(DAY.plusDays(1), LocalTime.of(14, 0), LocalTime.of(16, 0));
        assertTrue(closures.overlapping(nextDay).isEmpty());
    }

    @Test
    @DisplayName("Given closures 14:00-16:00 and 15:00-17:00, when 14:00-16:00 is removed, then 15:00-17:00 remains")
    void removesOnlyTheNamedClosure() {
        RoomClosures closures = RoomClosures.empty("R01")
                .with(on("14:00", "16:00"))
                .with(on("15:00", "17:00"))
                .without(on("14:00", "16:00"));

        assertEquals(List.of(on("15:00", "17:00")), closures.intervals());
        assertEquals(List.of(on("15:00", "17:00")), closures.overlapping(on("15:00", "16:00")));
    }

    @Test
    @DisplayName("Given R01 closed 14:00-16:00, when 14:00-15:00 is removed, then it is rejected because only exact closures can be removed")
    void rejectsRemovingClosureThatDoesNotExist() {
        RoomClosures closures = RoomClosures.empty("R01").with(on("14:00", "16:00"));

        ValidationException error = assertThrows(ValidationException.class, () -> closures.without(on("14:00", "15:00")));

        assertEquals("R01 has no closure on 2026-11-02 14:00-15:00.", error.getMessage());
        assertEquals(List.of(on("14:00", "16:00")), closures.intervals());
    }

    @Test
    @DisplayName("Given a list with the same closure twice, when closures are created, then they are rejected")
    void rejectsDuplicatesInList() {
        List<AvailabilityInterval> twice = List.of(on("14:00", "16:00"), on("14:00", "16:00"));

        assertThrows(ValidationException.class, () -> new RoomClosures("R01", twice));
    }

    @Test
    @DisplayName("Given a blank room ID, when closures are created, then they are rejected")
    void rejectsBlankRoomId() {
        assertThrows(ValidationException.class, () -> RoomClosures.empty(" "));
    }
}
