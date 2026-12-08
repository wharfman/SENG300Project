/*
 * SchedulingServiceClosureTest.java
 *
 * Unit tests for how SchedulingService applies room closures (CR-01): closures block
 * new suggestions, confirmations and acceptances, existing bookings and responses stay,
 * and affected scheduled events are flagged NEEDS_REPLAN.
 */
package com.campusplan.application.scheduling;

import com.campusplan.application.command.CommandHistory;
import com.campusplan.domain.AttendanceResponse;
import com.campusplan.domain.Availability;
import com.campusplan.domain.AvailabilityInterval;
import com.campusplan.domain.Event;
import com.campusplan.domain.EventDetails;
import com.campusplan.domain.EventStatus;
import com.campusplan.domain.Room;
import com.campusplan.domain.RoomClosures;
import com.campusplan.domain.ValidationException;
import com.campusplan.persistence.InMemoryAvailabilityRepository;
import com.campusplan.persistence.InMemoryClosureRepository;
import com.campusplan.persistence.InMemoryEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.campusplan.application.scheduling.SchedulingFixtures.DAY;
import static com.campusplan.application.scheduling.SchedulingFixtures.slot;
import static com.campusplan.domain.AttendanceResponse.ACCEPTED;
import static com.campusplan.domain.AttendanceResponse.DECLINED;
import static com.campusplan.domain.AttendanceResponse.PENDING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link SchedulingService} with room closures, over in-memory storage (AC-15). */
class SchedulingServiceClosureTest {

    /** Event storage shared by the service and the test. */
    private final InMemoryEventRepository events = new InMemoryEventRepository();

    /** Availability storage shared by the service and the test. */
    private final InMemoryAvailabilityRepository availability = new InMemoryAvailabilityRepository();

    /** Closure storage shared by the service and the test. */
    private final InMemoryClosureRepository closures = new InMemoryClosureRepository();

    /** Undo and redo history used by the service. */
    private final CommandHistory history = new CommandHistory();

    /** Service under test, over two rooms that seat six. */
    private final SchedulingService service = new SchedulingService(events,
            () -> List.of(new Room("R01", "Lab", 6, Set.of()), new Room("R02", "Hub", 6, Set.of())),
            availability, closures, history);

    /**
     * Stores E001, SCHEDULED in R01 13:00-15:00 with S001 and S002 ACCEPTED and S003 PENDING,
     * and draft E002 for S004 and S005. S001-S005 are free 09:00-18:00.
     */
    @BeforeEach
    void setUp() {
        for (String student : List.of("S001", "S002", "S003", "S004", "S005")) {
            availability.save(Availability.empty(student).with(slot("09:00", "18:00")));
        }
        Map<String, AttendanceResponse> responses = new LinkedHashMap<>();
        responses.put("S001", ACCEPTED);
        responses.put("S002", ACCEPTED);
        responses.put("S003", PENDING);
        events.save(new Event("E001", new EventDetails("Capstone project meeting", List.of("S001", "S002", "S003"),
                DAY, DAY, 120, Set.of(), 2), EventStatus.SCHEDULED, responses, "R01", slot("13:00", "15:00")));
        events.save(Event.draft("E002", new EventDetails("Study group", List.of("S004", "S005"),
                DAY, DAY, 60, Set.of(), 2)));
    }

    /**
     * Closes a room on {@link SchedulingFixtures#DAY}.
     *
     * @param roomId the room
     * @param start  start time, such as {@code "14:00"}
     * @param end    end time
     */
    private void close(String roomId, String start, String end) {
        AvailabilityInterval closure = slot(start, end);
        closures.save(closures.findByRoomId(roomId).orElse(RoomClosures.empty(roomId)).with(closure));
    }

    /**
     * Removes a closure added by {@link #close}.
     *
     * @param roomId the room
     * @param start  start time
     * @param end    end time
     */
    private void reopen(String roomId, String start, String end) {
        closures.save(closures.findByRoomId(roomId).orElseThrow().without(slot(start, end)));
    }

    /** Stores E003, SCHEDULED in R02 13:00-14:00 for S004 and S005. */
    private void scheduleE003InR02() {
        events.save(SchedulingFixtures.scheduled("E003", "R02", slot("13:00", "14:00"),
                Map.of("S004", PENDING, "S005", PENDING)));
    }

    @Test
    @DisplayName("Given no closures, when events are checked, then nothing is flagged")
    void nothingFlaggedWithoutClosures() {
        assertFalse(service.needsReplan("E001"));
        assertEquals(List.of(), service.flaggedEvents());
    }

    @Test
    @DisplayName("AC-15.1 to AC-15.3: Given R01 closed 14:00-16:00, when events are checked, then E001 is flagged by that closure and stays SCHEDULED with its room, time and responses, and E003 in R02 is not flagged")
    void closureFlagsOverlappingEvent() {
        scheduleE003InR02();
        Event before = events.findById("E001").orElseThrow();
        close("R01", "14:00", "16:00");

        assertTrue(service.needsReplan(" E001 "));
        assertEquals(List.of(slot("14:00", "16:00")), service.closuresAffecting("E001"));
        assertFalse(service.needsReplan("E003"));
        assertEquals(List.of(before), service.flaggedEvents());
        assertEquals(before, events.findById("E001").orElseThrow());
    }

    @Test
    @DisplayName("AC-15.4, AC-15.5: Given R01 closed 15:00-16:00 (touching E001) and R02 closed 13:00-15:00, when events are checked, then E001 is not flagged")
    void touchingOrOtherRoomClosuresDoNotFlag() {
        close("R01", "15:00", "16:00");
        close("R02", "13:00", "15:00");

        assertFalse(service.needsReplan("E001"));
        assertEquals(List.of(), service.flaggedEvents());
    }

    @Test
    @DisplayName("Given R01 closed on another date at E001's time, when E001 is checked, then it is not flagged")
    void closureOnAnotherDateDoesNotFlag() {
        closures.save(RoomClosures.empty("R01")
                .with(new AvailabilityInterval(DAY.plusDays(1), LocalTime.of(13, 0), LocalTime.of(15, 0))));

        assertFalse(service.needsReplan("E001"));
    }

    @Test
    @DisplayName("AC-15.6: Given two closures overlapping E001, when one is removed, then E001 is still flagged; when the other is removed too, then the flag clears")
    void removingLastClosureClearsFlag() {
        close("R01", "13:00", "14:00");
        close("R01", "14:00", "16:00");

        reopen("R01", "13:00", "14:00");
        assertTrue(service.needsReplan("E001"));
        assertEquals(List.of(slot("14:00", "16:00")), service.closuresAffecting("E001"));

        reopen("R01", "14:00", "16:00");
        assertFalse(service.needsReplan("E001"));
        assertEquals(List.of(), service.flaggedEvents());
    }

    @Test
    @DisplayName("AC-15.7: Given E001 flagged, when it is cancelled, then it is no longer flagged")
    void cancellingClearsFlag() {
        close("R01", "14:00", "16:00");

        service.cancel("E001");

        assertFalse(service.needsReplan("E001"));
        assertEquals(List.of(), service.closuresAffecting("E001"));
        assertEquals(List.of(), service.flaggedEvents());
    }

    @Test
    @DisplayName("Given E001 flagged and then cancelled, when the cancel is undone, then E001 is SCHEDULED and flagged again because the closure still exists")
    void undoingCancelRestoresFlag() {
        close("R01", "14:00", "16:00");
        service.cancel("E001");

        history.undo();

        assertEquals(EventStatus.SCHEDULED, events.findById("E001").orElseThrow().status());
        assertTrue(service.needsReplan("E001"));
    }

    @Test
    @DisplayName("Given a draft and R01 closed all day, when the draft is checked, then it is never flagged")
    void draftsAreNeverFlagged() {
        close("R01", "08:00", "22:00");

        assertFalse(service.needsReplan("E002"));
        assertEquals(List.of("E001"), service.flaggedEvents().stream().map(Event::id).toList());
    }

    @Test
    @DisplayName("Given an unknown event ID, when it is checked for a replan, then it is rejected")
    void unknownEventIsRejected() {
        assertThrows(ValidationException.class, () -> service.needsReplan("E999"));
    }

    @Test
    @DisplayName("AC-15.9: Given R01 closed 09:00-11:00, when suggestions are generated, then R01 is never offered at an overlapping time, the five extra rejections count against the room, and R01 at 11:00 is still offered")
    void closureBlocksSuggestions() {
        int rejectedBefore = service.suggest("E002").rejectedForRoom();
        close("R01", "09:00", "11:00");

        SuggestionResult result = service.suggest("E002");

        // 60-minute starts 08:30, 09:00, 09:30, 10:00 and 10:30 overlap the closure.
        assertEquals(rejectedBefore + 5, result.rejectedForRoom());
        for (Suggestion s : result.top()) {
            assertFalse(s.roomId().equals("R01") && s.slot().overlaps(slot("09:00", "11:00")), s.toString());
        }
        assertTrue(result.top().stream().anyMatch(s -> s.roomId().equals("R01") && s.slot().equals(slot("11:00", "12:00"))),
                result.top().toString());
    }

    @Test
    @DisplayName("AC-15.10: Given a suggestion for R01 09:00 shown before R01 was closed 09:00-10:00, when it is confirmed, then it is rejected naming the closure and nothing changes")
    void closureMakesSuggestionStale() {
        Suggestion best = service.suggest("E002").top().get(0);
        assertEquals("R01", best.roomId());
        assertEquals(slot("09:00", "10:00"), best.slot());
        close("R01", "09:00", "10:00");
        List<Event> before = events.findAll();

        ValidationException e = assertThrows(ValidationException.class, () -> service.confirm("E002", best));

        assertEquals("That suggestion is no longer valid: room closed 09:00-10:00.", e.getMessage());
        assertEquals(before, events.findAll());
    }

    @Test
    @DisplayName("AC-15.3, AC-15.11: Given R01 closed 14:00-16:00 over E001, when S003 is recorded as ACCEPTED, then it is rejected, S003 stays PENDING, and E001 keeps its room, time and responses")
    void closureBlocksAcceptance() {
        Event before = events.findById("E001").orElseThrow();
        close("R01", "14:00", "16:00");

        ValidationException e = assertThrows(ValidationException.class,
                () -> service.recordResponse("E001", "S003", ACCEPTED));

        assertEquals("Cannot accept event E001: R01 is closed 14:00-16:00 on 2026-11-03.", e.getMessage());
        assertEquals(before, events.findById("E001").orElseThrow());
    }

    @Test
    @DisplayName("Given R01 closed 14:00-16:00 and 14:30-15:30, when an ACCEPTED is recorded on E001, then the error names both closures")
    void acceptanceErrorNamesEveryClosure() {
        close("R01", "14:00", "16:00");
        close("R01", "14:30", "15:30");

        ValidationException e = assertThrows(ValidationException.class,
                () -> service.recordResponse("E001", "S003", ACCEPTED));

        assertEquals("Cannot accept event E001: R01 is closed 14:00-16:00, 14:30-15:30 on 2026-11-03.", e.getMessage());
    }

    @Test
    @DisplayName("AC-15.12, UC-15 A1: Given R01 closed over E001, when DECLINED and PENDING are recorded, then both are saved")
    void closureAllowsOtherResponses() {
        close("R01", "14:00", "16:00");

        service.recordResponse("E001", "S001", DECLINED);
        service.recordResponse("E001", "S002", PENDING);

        Event stored = events.findById("E001").orElseThrow();
        assertEquals(DECLINED, stored.responses().get("S001"));
        assertEquals(PENDING, stored.responses().get("S002"));
    }

    @Test
    @DisplayName("Given a closure of R02 at E001's time, or of R01 at 15:00-16:00 just after it, when S003 is recorded as ACCEPTED on E001, then it is saved")
    void unrelatedClosuresDoNotBlockAcceptance() {
        close("R02", "13:00", "15:00");
        close("R01", "15:00", "16:00");

        Event updated = service.recordResponse("E001", "S003", ACCEPTED);

        assertEquals(ACCEPTED, updated.responses().get("S003"));
    }

    @Test
    @DisplayName("AC-15.14: Given R01 closed over E001, when S001 (ACCEPTED on E001) accepts another event at 13:00, then it is rejected because the commitment to E001 is kept")
    void closureKeepsCommitments() {
        close("R01", "14:00", "16:00");
        events.save(SchedulingFixtures.scheduled("E003", "R02", slot("13:00", "14:00"),
                Map.of("S001", PENDING, "S004", PENDING)));

        assertThrows(ValidationException.class, () -> service.recordResponse("E003", "S001", ACCEPTED));
        assertEquals(PENDING, events.findById("E003").orElseThrow().responses().get("S001"));
    }
}
