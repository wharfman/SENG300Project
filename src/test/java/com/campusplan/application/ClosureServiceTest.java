/*
 * ClosureServiceTest.java
 *
 * Unit tests for ClosureService: adding, removing and listing closures, the events
 * a closure affects, and undo and redo of closure changes.
 */
package com.campusplan.application;

import com.campusplan.application.command.CommandHistory;
import com.campusplan.application.scheduling.SchedulingService;
import com.campusplan.domain.AttendanceResponse;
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
import com.campusplan.persistence.RoomRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link ClosureService} over in-memory storage (AC-14, AC-15.15). */
class ClosureServiceTest {

    /** The date every closure uses. */
    private static final LocalDate DAY = LocalDate.of(2026, 11, 2);

    /** Two rooms. */
    private static final RoomRepository ROOMS =
            () -> List.of(new Room("R01", "Maple Hall 101", 6, Set.of()), new Room("R02", "Maple Hall 204", 4, Set.of()));

    /** Closure storage. */
    private final InMemoryClosureRepository repository = new InMemoryClosureRepository();

    /** Event storage. */
    private final InMemoryEventRepository events = new InMemoryEventRepository();

    /** Undo and redo history shared by both services. */
    private final CommandHistory history = new CommandHistory();

    /** Service under test. */
    private final ClosureService service = new ClosureService(repository, ROOMS, events, history);

    /** Works out the NEEDS_REPLAN flag from the same storage. */
    private final SchedulingService scheduling =
            new SchedulingService(events, ROOMS, new InMemoryAvailabilityRepository(), repository, history);

    /** Stores E001, SCHEDULED in R01 on {@link #DAY} 13:00-15:00, and draft E002. */
    @BeforeEach
    void setUp() {
        EventDetails details = new EventDetails("Capstone project meeting", List.of("S001", "S002"), DAY, DAY, 120, Set.of(), 2);
        events.save(new Event("E001", details, EventStatus.SCHEDULED,
                Map.of("S001", AttendanceResponse.ACCEPTED, "S002", AttendanceResponse.PENDING), "R01", at("13:00", "15:00")));
        events.save(Event.draft("E002", details));
    }

    /** Builds an interval on {@link #DAY} from "HH:mm" strings. */
    private static AvailabilityInterval at(String start, String end) {
        return new AvailabilityInterval(DAY, LocalTime.parse(start), LocalTime.parse(end));
    }

    /** Adds a closure on {@link #DAY}. */
    private AvailabilityInterval add(String roomId, String start, String end) {
        return service.add(roomId, DAY, LocalTime.parse(start), LocalTime.parse(end));
    }

    /** Removes a closure on {@link #DAY}. */
    private AvailabilityInterval remove(String roomId, String start, String end) {
        return service.remove(roomId, DAY, LocalTime.parse(start), LocalTime.parse(end));
    }

    @Test
    @DisplayName("AC-14.1: Given R01 with no closures, when it is closed 14:00-16:00, then the closure is stored")
    void addStoresClosure() {
        assertEquals(at("14:00", "16:00"), add(" R01 ", "14:00", "16:00"));

        assertEquals(List.of(RoomClosures.empty("R01").with(at("14:00", "16:00"))), service.list());
    }

    @Test
    @DisplayName("AC-14.2: Given R01 closed 14:00-16:00, when the same closure is added, then it is rejected and nothing changes")
    void rejectsDuplicate() {
        add("R01", "14:00", "16:00");

        ValidationException e = assertThrows(ValidationException.class, () -> add("R01", "14:00", "16:00"));

        assertEquals("R01 is already closed on 2026-11-02 14:00-16:00.", e.getMessage());
        assertEquals(List.of(at("14:00", "16:00")), service.list().get(0).intervals());
    }

    @Test
    @DisplayName("AC-14.7, AC-14.8: Given an unknown room or an invalid time, when a closure is added, then it is rejected and nothing is stored")
    void rejectsUnknownRoomAndInvalidTimes() {
        ValidationException unknown = assertThrows(ValidationException.class, () -> add("R99", "14:00", "16:00"));
        ValidationException offBoundary = assertThrows(ValidationException.class, () -> add("R01", "14:15", "16:00"));
        ValidationException empty = assertThrows(ValidationException.class, () -> add("R01", "15:00", "15:00"));
        ValidationException early = assertThrows(ValidationException.class, () -> add("R01", "07:30", "09:00"));

        assertEquals("No room with ID R99.", unknown.getMessage());
        assertEquals("Times must be on a 30-minute boundary, such as 09:00 or 09:30.", offBoundary.getMessage());
        assertEquals("Start time must be before end time.", empty.getMessage());
        assertEquals("Times must be within opening hours 08:00-22:00.", early.getMessage());
        assertEquals(List.of(), service.list());
    }

    @Test
    @DisplayName("AC-14.4: Given closures 14:00-16:00 and 15:00-17:00, when 14:00-16:00 is removed, then 15:00-17:00 remains")
    void removeKeepsOtherClosures() {
        add("R01", "14:00", "16:00");
        add("R01", "15:00", "17:00");

        assertEquals(at("14:00", "16:00"), remove("R01", "14:00", "16:00"));

        assertEquals(List.of(at("15:00", "17:00")), service.list().get(0).intervals());
    }

    @Test
    @DisplayName("AC-14.6: Given no closure of R01 at 14:00-16:00, when it is removed, then it is rejected")
    void rejectsRemovingMissingClosure() {
        ValidationException none = assertThrows(ValidationException.class, () -> remove("R01", "14:00", "16:00"));
        add("R01", "14:00", "16:00");
        ValidationException notExact = assertThrows(ValidationException.class, () -> remove("R01", "14:00", "15:00"));

        assertEquals("R01 has no closure on 2026-11-02 14:00-16:00.", none.getMessage());
        assertEquals("R01 has no closure on 2026-11-02 14:00-15:00.", notExact.getMessage());
        assertEquals(List.of(at("14:00", "16:00")), service.list().get(0).intervals());
    }

    @Test
    @DisplayName("AC-14.9, AC-14.10: Given closures in R02 then R01, when they are listed, then they are by room ID; rooms whose closures were all removed are left out")
    void listsByRoom() {
        assertEquals(List.of(), service.list());
        add("R02", "09:00", "10:00");
        add("R01", "14:00", "16:00");
        add("R01", "08:00", "09:00");

        assertEquals(List.of("R01", "R02"), service.list().stream().map(RoomClosures::roomId).toList());
        assertEquals(List.of(at("08:00", "09:00"), at("14:00", "16:00")), service.list().get(0).intervals());

        remove("R02", "09:00", "10:00");
        assertEquals(List.of("R01"), service.list().stream().map(RoomClosures::roomId).toList());
    }

    @Test
    @DisplayName("AC-15.1: Given E001 in R01 13:00-15:00, when the events a closure affects are found, then only overlapping closures of R01 affect it")
    void findsAffectedEvents() {
        assertEquals(List.of("E001"), service.affectedEvents("R01", at("14:00", "16:00")).stream().map(Event::id).toList());
        assertEquals(List.of(), service.affectedEvents("R01", at("15:00", "16:00")));
        assertEquals(List.of(), service.affectedEvents("R02", at("13:00", "15:00")));
    }

    @Test
    @DisplayName("AC-14.11, AC-15.15: Given a closure that flagged E001 was just added, when it is undone, then the closure is gone and E001 is not flagged; redo brings both back")
    void undoAndRedoAdd() {
        add("R01", "14:00", "16:00");
        assertTrue(scheduling.needsReplan("E001"));

        assertEquals("Close R01 on 2026-11-02 14:00-16:00", history.undo());
        assertEquals(List.of(), service.list());
        assertFalse(scheduling.needsReplan("E001"));

        assertEquals("Close R01 on 2026-11-02 14:00-16:00", history.redo());
        assertTrue(scheduling.needsReplan("E001"));
    }

    @Test
    @DisplayName("AC-14.12: Given a closure was just removed, when it is undone, then the closure and the flag are back")
    void undoRemove() {
        add("R01", "14:00", "16:00");
        remove("R01", "14:00", "16:00");
        assertFalse(scheduling.needsReplan("E001"));

        assertEquals("Reopen R01 on 2026-11-02 14:00-16:00", history.undo());

        assertEquals(List.of(at("14:00", "16:00")), service.list().get(0).intervals());
        assertTrue(scheduling.needsReplan("E001"));
    }

    @Test
    @DisplayName("AC-14.14: Given a rejected duplicate closure, when the organizer undoes, then the last successful change is undone instead")
    void rejectedChangesAreNotRecorded() {
        add("R01", "14:00", "16:00");
        add("R01", "16:00", "17:00");
        assertThrows(ValidationException.class, () -> add("R01", "16:00", "17:00"));

        assertEquals("Close R01 on 2026-11-02 16:00-17:00", history.undo());
        assertEquals(List.of(at("14:00", "16:00")), service.list().get(0).intervals());
    }
}
