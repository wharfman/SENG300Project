
/*
 * CampusPlanCliReschedulingAcceptanceTest.java
 *
 * Acceptance tests for replacement plans and rescheduling history (CR-02)
 * through the CLI over real persisted data.
 */
package com.campusplan.ui;

import com.campusplan.application.AvailabilityService;
import com.campusplan.application.ClosureService;
import com.campusplan.application.EventService;
import com.campusplan.application.RoomService;
import com.campusplan.application.SeedLoader;
import com.campusplan.application.StudentService;
import com.campusplan.application.command.CommandHistory;
import com.campusplan.application.scheduling.SchedulingService;
import com.campusplan.domain.Availability;
import com.campusplan.domain.AvailabilityInterval;
import com.campusplan.domain.Event;
import com.campusplan.domain.EventDetails;
import com.campusplan.domain.EventStatus;
import com.campusplan.domain.Room;
import com.campusplan.persistence.JsonDataStore;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.campusplan.domain.AttendanceResponse.ACCEPTED;
import static com.campusplan.domain.AttendanceResponse.DECLINED;
import static com.campusplan.domain.AttendanceResponse.PENDING;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies the organizer's replacement workflow, including preview,
 * confirmation, cancellation, history, undo, redo and restart.
 */
class CampusPlanCliReschedulingAcceptanceTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 2);

    private static final List<Room> CATALOGUE = List.of(
            new Room("R01", "Lab", 6, Set.of()),
            new Room("R02", "Hub", 6, Set.of()));

    /** Fresh temporary folder for each test. */
    @TempDir
    Path dir;

    private Path file() {
        return dir.resolve("campusplan.json");
    }

    private AvailabilityInterval slot(String start, String end) {
        return new AvailabilityInterval(
                DAY, LocalTime.parse(start), LocalTime.parse(end));
    }

    /**
     * Creates a scheduled event with three invitees and different responses.
     * Ada and Grace can attend both times, while Alan can only attend
     * the original time.
     *
     * @return the original scheduled event
     */
    private Event createFixture() {
        JsonDataStore store = JsonDataStore.open(file(), CATALOGUE);
        StudentService students = new StudentService(store.students());

        students.create("Ada", "ada@example.com");
        students.create("Grace", "grace@example.com");
        students.create("Alan", "alan@example.com");

        store.availability().save(
                Availability.empty("S001").with(slot("13:00", "15:00")));

        store.availability().save(
                Availability.empty("S002").with(slot("13:00", "15:00")));

        store.availability().save(
                Availability.empty("S003").with(slot("13:00", "14:00")));

        Event original = new Event(
                "E001",
                new EventDetails(
                        "Meeting",
                        List.of("S001", "S002", "S003"),
                        DAY, DAY, 60, Set.of(), 2),
                EventStatus.SCHEDULED,
                Map.of(
                        "S001", ACCEPTED,
                        "S002", DECLINED,
                        "S003", PENDING),
                "R01",
                slot("13:00", "14:00"));

        store.events().save(original);
        return original;
    }

    /**
     * Reopens the data file and retrieves the event.
     *
     * @return the persisted event
     */
    private Event savedEvent() {
        return JsonDataStore.open(file(), List.of())
                .events().findById("E001").orElseThrow();
    }

    /**
     * Runs a CLI session over the data file with a shared command history.
     * Each invocation creates a new application session.
     *
     * @param lines operator input, without the final quit command
     * @return the complete CLI output
     */
    private String session(String... lines) {
        JsonDataStore store = JsonDataStore.open(file(), List.of());
        CommandHistory history = new CommandHistory();
        StudentService students = new StudentService(
                store.students(), history);

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        BufferedReader in = new BufferedReader(
                new StringReader(String.join("\n", lines) + "\n0\n"));

        new CampusPlanCli(
                students,
                new RoomService(store.rooms()),
                new AvailabilityService(
                        store.availability(), students,
                        store.events(), history),
                new EventService(store.events(), students, history),
                new SchedulingService(
                        store.events(), store.rooms(),
                        store.availability(), store.closures(), history),
                new ClosureService(
                        store.closures(), store.rooms(),
                        store.events(), history),
                SeedLoader.NONE,
                history,
                in,
                new PrintStream(bytes, true, StandardCharsets.UTF_8)
        ).run();

        return bytes.toString(StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("The menu offers rescheduling and history without removing closure options")
    void menuOffersRescheduling() {
        createFixture();

        String output = session();

        assertTrue(output.contains("23. List room closures"), output);
        assertTrue(output.contains("24. Reschedule event"), output);
        assertTrue(output.contains("25. View rescheduling history"), output);
    }

    @Test
    @DisplayName("A room-only preview shows both reservations and preserves responses")
    void roomOnlyPreview() {
        Event original = createFixture();

        String output = session("24", "E001", "1", "NO");

        assertTrue(output.contains(
                "Top replacement suggestions for E001"), output);
        assertTrue(output.contains(
                "Replacement preview for E001"), output);
        assertTrue(output.contains(
                "Current reservation: R01 Lab, 2026-11-02 13:00-14:00"), output);
        assertTrue(output.contains(
                "Proposed reservation: R02 Hub, 2026-11-02 13:00-14:00"), output);
        assertTrue(output.contains("Eligible students: 3 of 3"), output);
        assertTrue(output.contains("S001 Ada"), output);
        assertTrue(output.contains("S002 Grace"), output);
        assertTrue(output.contains("S003 Alan"), output);
        assertTrue(output.contains(
                "Room-only change: all attendance responses will be preserved."), output);

        assertEquals(original, savedEvent());
    }

    @Test
    @DisplayName("Confirming a room-only replacement preserves responses and records history")
    void confirmsRoomOnlyReplacement() {
        Event original = createFixture();

        String output = session("24", "E001", "1", "YES");

        assertTrue(output.contains("Rescheduled E001 Meeting"), output);
        assertTrue(output.contains(
                "Previous reservation and responses saved in rescheduling history."), output);

        Event replacement = savedEvent();

        assertEquals("R02", replacement.roomId());
        assertEquals(original.slot(), replacement.slot());
        assertEquals(original.responses(), replacement.responses());
        assertEquals(EventStatus.SCHEDULED, replacement.status());
        assertEquals(1, replacement.history().size());
        assertEquals(original.roomId(), replacement.history().get(0).roomId());
        assertEquals(original.slot(), replacement.history().get(0).slot());
        assertEquals(original.responses(), replacement.history().get(0).responses());
    }

    @Test
    @DisplayName("A time-changing preview identifies lost eligibility and response resets")
    void timeChangePreview() {
        Event original = createFixture();

        String output = session("24", "E001", "2", "NO");

        assertTrue(output.contains("Replacement preview for E001"), output);
        assertTrue(output.contains("Eligible students: 2 of 3"), output);
        assertTrue(output.contains("Students losing eligibility:"), output);
        assertTrue(output.contains("S003 Alan:"), output);
        assertTrue(output.contains(
                "Date or time changed: all responses will reset to PENDING."), output);
        assertTrue(output.contains("S001 Ada: ACCEPTED -> PENDING"), output);
        assertTrue(output.contains("S002 Grace: DECLINED -> PENDING"), output);

        assertEquals(original, savedEvent());
    }

    @Test
    @DisplayName("Confirming a time change resets all responses and records the old plan")
    void confirmsTimeChange() {
        Event original = createFixture();

        String output = session("24", "E001", "2", "YES");

        assertTrue(output.contains("Rescheduled E001 Meeting"), output);

        Event replacement = savedEvent();

        assertNotEquals(original.slot(), replacement.slot());
        assertEquals(Map.of(
                "S001", PENDING,
                "S002", PENDING,
                "S003", PENDING), replacement.responses());

        assertEquals(1, replacement.history().size());
        assertEquals(original.roomId(), replacement.history().get(0).roomId());
        assertEquals(original.slot(), replacement.history().get(0).slot());
        assertEquals(original.responses(), replacement.history().get(0).responses());
    }

    @Test
    @DisplayName("Discarding a replacement preview leaves the event and data file unchanged")
    void discardsPreview() throws IOException {
        Event original = createFixture();
        byte[] before = Files.readAllBytes(file());

        String output = session("24", "E001", "2", "NO");

        assertTrue(output.contains(
                "Replacement discarded; nothing changed."), output);
        assertFalse(output.contains("Rescheduled E001"), output);
        assertEquals(original, savedEvent());
        assertArrayEquals(before, Files.readAllBytes(file()));
    }

    @Test
    @DisplayName("Leaving the replacement selection blank changes nothing")
    void blankSelectionChangesNothing() throws IOException {
        Event original = createFixture();
        byte[] before = Files.readAllBytes(file());

        String output = session("24", "E001", "");

        assertTrue(output.contains(
                "No replacement selected; nothing changed."), output);
        assertEquals(original, savedEvent());
        assertArrayEquals(before, Files.readAllBytes(file()));
    }

    @Test
    @DisplayName("Invalid replacement selections are rejected and the CLI continues")
    void rejectsInvalidSelections() {
        Event original = createFixture();

        String output = session(
                "24", "E001", "99",
                "24", "E001", "abc",
                "12", "E001");

        assertTrue(output.contains("Error: Suggestion number must be 1-"), output);
        assertTrue(output.contains(
                "Error: Suggestion number must be a whole number."), output);
        assertTrue(output.contains("ID:                 E001"), output);
        assertEquals(original, savedEvent());
    }

    @Test
    @DisplayName("When every replacement is blocked, the original plan remains flagged")
    void noQualifyingReplacements() {
        Event original = createFixture();

        String output = session(
                "21", "R01", "2026-11-02", "08:00", "22:00",
                "21", "R02", "2026-11-02", "08:00", "22:00",
                "24", "E001");

        assertTrue(output.contains("No replacement suggestions"), output);
        assertTrue(output.contains("Rejected for the room"), output);
        assertTrue(output.contains("Rejected for attendance"), output);
        assertTrue(output.contains(
                "The current reservation and responses remain unchanged."), output);
        assertTrue(output.contains("use option 16 to cancel it"), output);
        assertTrue(output.contains("SCHEDULED NEEDS_REPLAN"), output);

        assertEquals(original, savedEvent());
    }

    @Test
    @DisplayName("Viewing an event with no history reports that no previous plans exist")
    void emptyHistory() {
        Event original = createFixture();

        String output = session("25", "E001");

        assertTrue(output.contains("No rescheduling history."), output);
        assertEquals(original, savedEvent());
    }

    @Test
    @DisplayName("History displays the previous reservation and all previous responses after restart")
    void historySurvivesRestart() throws IOException {
        createFixture();

        session("24", "E001", "2", "YES");

        Event replacement = savedEvent();
        byte[] before = Files.readAllBytes(file());

        String output = session("25", "E001");

        assertTrue(output.contains("Rescheduling history for E001 Meeting"), output);
        assertTrue(output.contains("Previous reservation 1:"), output);
        assertTrue(output.contains(
                "Room and time: R01 Lab, 2026-11-02 13:00-14:00"), output);

        assertTrue(output.matches("(?s).*S001\\s+Ada\\s+ACCEPTED.*"), output);
        assertTrue(output.matches("(?s).*S002\\s+Grace\\s+DECLINED.*"), output);
        assertTrue(output.matches("(?s).*S003\\s+Alan\\s+PENDING.*"), output);

        assertTrue(output.contains("Current status: SCHEDULED"), output);
        assertEquals(replacement, savedEvent());
        assertArrayEquals(before, Files.readAllBytes(file()));
    }

    @Test
    @DisplayName("Undo restores the original plan and history as one operation")
    void undoRestoresOriginal() {
        Event original = createFixture();

        String output = session(
                "24", "E001", "2", "YES",
                "19",
                "25", "E001");

        assertTrue(output.contains("Undone: Reschedule event E001"), output);
        assertTrue(output.contains("No rescheduling history."), output);
        assertEquals(original, savedEvent());
    }

    @Test
    @DisplayName("Redo reapplies the replacement and its history as one operation")
    void redoRestoresReplacement() {
        Event original = createFixture();

        String output = session(
                "24", "E001", "2", "YES",
                "19", "20",
                "25", "E001");

        assertTrue(output.contains("Undone: Reschedule event E001"), output);
        assertTrue(output.contains("Redone: Reschedule event E001"), output);
        assertTrue(output.contains("Previous reservation 1:"), output);

        Event replacement = savedEvent();

        assertNotEquals(original.slot(), replacement.slot());
        assertTrue(replacement.responses().values().stream()
                .allMatch(response -> response == PENDING));
        assertEquals(1, replacement.history().size());
        assertEquals(original.responses(), replacement.history().get(0).responses());
    }

    @Test
    @DisplayName("A cancelled event cannot be rescheduled")
    void rejectsCancelledEvent() {
        createFixture();

        String output = session(
                "16", "E001", "YES",
                "24", "E001");

        assertTrue(output.contains(
                "Error: Only SCHEDULED events can get replacement suggestions; event E001 is CANCELLED."), output);
        assertEquals(EventStatus.CANCELLED, savedEvent().status());
        assertTrue(savedEvent().history().isEmpty());
    }

    @Test
    @DisplayName("A draft event cannot be rescheduled")
    void rejectsDraftEvent() {
        createFixture();

        String output = session(
                "10", "Draft meeting", "S001,S002",
                "2026-11-02", "", "60", "", "2",
                "24", "E002");

        assertTrue(output.contains("Created draft E002"), output);
        assertTrue(output.contains(
                "Error: Only SCHEDULED events can get replacement suggestions; event E002 is DRAFT."), output);
    }

    @Test
    @DisplayName("The retained P2 file supports closure, discarded preview, replacement and restart")
    void replacesFlaggedEventFromP2File() throws IOException {
        Path sample = Path.of("sample-data", "campusplan-p2.json");
        byte[] originalBytes = Files.readAllBytes(sample);

        Files.copy(sample, file());

        Event original = savedEvent();

        String discarded = session(
                "21", "R01", "2026-11-02", "14:00", "16:00",
                "24", "E001", "1", "NO");

        assertTrue(discarded.contains("SCHEDULED NEEDS_REPLAN"), discarded);
        assertTrue(discarded.contains(
                "Replacement discarded; nothing changed."), discarded);
        assertEquals(original, savedEvent());

        String confirmed = session(
                "24", "E001", "1", "YES",
                "25", "E001");

        assertTrue(confirmed.contains("Rescheduled E001"), confirmed);
        assertTrue(confirmed.contains("Previous reservation 1:"), confirmed);

        Event replacement = savedEvent();

        assertNotEquals(original, replacement);
        assertEquals(1, replacement.history().size());
        assertEquals(original.roomId(), replacement.history().get(0).roomId());
        assertEquals(original.slot(), replacement.history().get(0).slot());
        assertEquals(original.responses(), replacement.history().get(0).responses());

        String restarted = session("12", "E001", "25", "E001");

        assertTrue(restarted.contains("Previous reservation 1:"), restarted);
        assertFalse(restarted.contains("Needs replan:"), restarted);

        assertArrayEquals(originalBytes, Files.readAllBytes(sample));
        assertArrayEquals(originalBytes,
                Files.readAllBytes(dir.resolve("campusplan.json.v2-backup")));
    }
}
