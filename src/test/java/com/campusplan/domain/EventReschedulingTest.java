
/*
 * EventReschedulingTest.java
 *
 * Unit tests for replacement plans, attendance responses
 * and rescheduling history (CR-02).
 */
package com.campusplan.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class EventReschedulingTest {

    private static final LocalDate DAY =
            LocalDate.of(2026, 11, 2);

    private static final AvailabilityInterval ORIGINAL =
            new AvailabilityInterval(DAY,
                    LocalTime.of(13, 0), LocalTime.of(14, 0));

    private static final AvailabilityInterval REPLACEMENT =
            new AvailabilityInterval(DAY,
                    LocalTime.of(15, 0), LocalTime.of(16, 0));

    private static Event scheduledEvent() {
        EventDetails details = new EventDetails(
                "Meeting",
                List.of("S001", "S002", "S003"),
                DAY, DAY.plusDays(2), 60, Set.of(), 2);

        return new Event("E001", details, EventStatus.SCHEDULED,
                Map.of(
                        "S001", AttendanceResponse.ACCEPTED,
                        "S002", AttendanceResponse.DECLINED,
                        "S003", AttendanceResponse.PENDING),
                "R01", ORIGINAL);
    }

    @Test
    @DisplayName("Existing events start with empty rescheduling history")
    void initialHistoryIsEmpty() {
        assertTrue(scheduledEvent().history().isEmpty());
    }

    @Test
    @DisplayName("A room-only change preserves all attendance responses")
    void roomOnlyChangePreservesResponses() {
        Event original = scheduledEvent();
        Event updated = original.reschedule("R02", ORIGINAL);

        assertEquals("R02", updated.roomId());
        assertEquals(ORIGINAL, updated.slot());
        assertEquals(original.responses(), updated.responses());
        assertEquals(EventStatus.SCHEDULED, updated.status());
        assertEquals(original.id(), updated.id());
        assertEquals(original.details(), updated.details());
    }

    @Test
    @DisplayName("A time change resets every response to PENDING")
    void timeChangeResetsResponses() {
        Event updated = scheduledEvent()
                .reschedule("R01", REPLACEMENT);

        assertEquals(REPLACEMENT, updated.slot());
        assertTrue(updated.responses().values().stream()
                .allMatch(r -> r == AttendanceResponse.PENDING));
    }

    @Test
    @DisplayName("A date change resets every response to PENDING")
    void dateChangeResetsResponses() {
        AvailabilityInterval nextDay = new AvailabilityInterval(
                DAY.plusDays(1), ORIGINAL.start(), ORIGINAL.end());

        Event updated = scheduledEvent()
                .reschedule("R01", nextDay);

        assertEquals(nextDay, updated.slot());
        assertTrue(updated.responses().values().stream()
                .allMatch(r -> r == AttendanceResponse.PENDING));
    }

    @Test
    @DisplayName("Rescheduling records the previous reservation and responses")
    void previousPlanIsRecorded() {
        Event original = scheduledEvent();
        Event updated = original.reschedule("R02", REPLACEMENT);

        assertEquals(1, updated.history().size());

        ReschedulingHistoryEntry entry = updated.history().get(0);

        assertEquals(original.roomId(), entry.roomId());
        assertEquals(original.slot(), entry.slot());
        assertEquals(original.responses(), entry.responses());
        assertTrue(original.history().isEmpty());
    }

    @Test
    @DisplayName("Multiple replacements retain history in order")
    void multipleReplacementsRetainHistory() {
        Event original = scheduledEvent();
        Event first = original.reschedule("R02", ORIGINAL);
        Event second = first.reschedule("R03", REPLACEMENT);

        assertEquals(2, second.history().size());
        assertEquals("R01", second.history().get(0).roomId());
        assertEquals("R02", second.history().get(1).roomId());
        assertEquals(first.responses(),
                second.history().get(1).responses());
    }

    @Test
    @DisplayName("An identical replacement is rejected")
    void identicalReplacementIsRejected() {
        Event original = scheduledEvent();

        assertThrows(ValidationException.class,
                () -> original.reschedule("R01", ORIGINAL));
    }

    @Test
    @DisplayName("Draft and cancelled events cannot be rescheduled")
    void onlyScheduledEventsCanBeRescheduled() {
        Event original = scheduledEvent();
        Event draft = Event.draft("E002", original.details());
        Event cancelled = original.cancel();

        assertThrows(ValidationException.class,
                () -> draft.reschedule("R02", REPLACEMENT));

        assertThrows(ValidationException.class,
                () -> cancelled.reschedule("R02", REPLACEMENT));
    }

    @Test
    @DisplayName("Attendance updates preserve rescheduling history")
    void attendanceUpdatesPreserveHistory() {
        Event rescheduled = scheduledEvent()
                .reschedule("R02", REPLACEMENT);

        Event updated = rescheduled.withResponse(
                "S001", AttendanceResponse.DECLINED);

        assertEquals(rescheduled.history(), updated.history());
        assertEquals(AttendanceResponse.ACCEPTED,
                updated.history().get(0).responses().get("S001"));
    }

    @Test
    @DisplayName("Cancelling an event preserves rescheduling history")
    void cancellationPreservesHistory() {
        Event rescheduled = scheduledEvent()
                .reschedule("R02", REPLACEMENT);

        Event cancelled = rescheduled.cancel();

        assertEquals(EventStatus.CANCELLED, cancelled.status());
        assertEquals(rescheduled.history(), cancelled.history());
        assertNull(cancelled.roomId());
        assertNull(cancelled.slot());
    }

    @Test
    @DisplayName("Historical plans and responses are read-only")
    void historyIsReadOnly() {
        Event updated = scheduledEvent()
                .reschedule("R02", REPLACEMENT);

        assertThrows(UnsupportedOperationException.class,
                () -> updated.history().clear());

        assertThrows(UnsupportedOperationException.class,
                () -> updated.history().get(0).responses().put(
                        "S001", AttendanceResponse.PENDING));
    }
}
