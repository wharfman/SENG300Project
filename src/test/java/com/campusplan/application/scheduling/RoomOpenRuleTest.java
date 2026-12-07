/*
 * RoomOpenRuleTest.java
 *
 * Unit tests for RoomOpenRule: overlapping closures reject a room, times that only
 * touch a closure pass, and other rooms and dates are not affected.
 */
package com.campusplan.application.scheduling;

import com.campusplan.domain.AvailabilityInterval;
import com.campusplan.domain.Room;
import com.campusplan.domain.RoomClosures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.campusplan.application.scheduling.SchedulingFixtures.DAY;
import static com.campusplan.application.scheduling.SchedulingFixtures.draft;
import static com.campusplan.application.scheduling.SchedulingFixtures.slot;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Candidate times compared with closures of the same room (CR-01, AC-15.9). */
class RoomOpenRuleTest {

    /** Rule under test. */
    private final RoomOpenRule rule = new RoomOpenRule();

    /** The candidate room. */
    private final Room room = new Room("R01", "Lab", 6, Set.of());

    /**
     * A schedule with no events and the given closures.
     *
     * @param closures each room's closures
     * @return the schedule
     */
    private static Schedule withClosures(RoomClosures... closures) {
        Map<String, RoomClosures> byRoom = new HashMap<>();
        for (RoomClosures c : closures) {
            byRoom.put(c.roomId(), c);
        }
        return new Schedule(List.of(), Map.of(), byRoom);
    }

    /** R01 closed 13:00-15:00. */
    private final Schedule closed = withClosures(RoomClosures.empty("R01").with(slot("13:00", "15:00")));

    @Test
    @DisplayName("Given no closures, when any time is checked, then it passes")
    void passesWithNoClosures() {
        assertEquals(Optional.empty(), rule.check(draft(2, Set.of()), room, slot("13:00", "14:00"), withClosures()));
    }

    @ParameterizedTest
    @CsvSource({"13:00, 14:00", "12:30, 13:30", "14:30, 15:30", "12:00, 16:00"})
    @DisplayName("Given R01 closed 13:00-15:00, when an overlapping time is checked, then it fails naming the closure")
    void rejectsOverlappingClosure(String start, String end) {
        assertEquals(Optional.of("room closed 13:00-15:00"),
                rule.check(draft(2, Set.of()), room, slot(start, end), closed));
    }

    @ParameterizedTest
    @CsvSource({"12:00, 13:00", "15:00, 16:00"})
    @DisplayName("Given R01 closed 13:00-15:00, when a time that only touches it is checked, then it passes")
    void allowsTouchingTimes(String start, String end) {
        assertEquals(Optional.empty(), rule.check(draft(2, Set.of()), room, slot(start, end), closed));
    }

    @Test
    @DisplayName("Given R02 closed 13:00-15:00, or R01 closed on another date, when R01 at 13:00 is checked, then it passes")
    void ignoresOtherRoomsAndDates() {
        Schedule otherRoom = withClosures(RoomClosures.empty("R02").with(slot("13:00", "15:00")));
        Schedule otherDate = withClosures(RoomClosures.empty("R01")
                .with(new AvailabilityInterval(DAY.plusDays(1), LocalTime.of(13, 0), LocalTime.of(15, 0))));

        assertEquals(Optional.empty(), rule.check(draft(2, Set.of()), room, slot("13:00", "14:00"), otherRoom));
        assertEquals(Optional.empty(), rule.check(draft(2, Set.of()), room, slot("13:00", "14:00"), otherDate));
    }

    @Test
    @DisplayName("Given R01 closed 14:00-16:00 and 15:00-17:00, when 15:00-16:00 is checked, then it fails naming both closures")
    void namesEveryOverlappingClosure() {
        Schedule both = withClosures(RoomClosures.empty("R01").with(slot("14:00", "16:00")).with(slot("15:00", "17:00")));

        assertEquals(Optional.of("room closed 14:00-16:00, 15:00-17:00"),
                rule.check(draft(2, Set.of()), room, slot("15:00", "16:00"), both));
    }
}
