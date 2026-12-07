/*
 * CampusPlanCliUndoAcceptanceTest.java
 *
 * Acceptance tests for the FR-08 end-user scenarios: undoing and redoing changes through
 * the menu, including attendance responses, a new change clearing redo, failed operations and exports staying out of the
 * history, and the restored state surviving a restart. Each session runs the CLI over a
 * real data file in a temporary folder with the seed room catalogue, wired as in Main.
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
import com.campusplan.persistence.JsonDataStore;
import com.campusplan.persistence.JsonRoomRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Undo and redo scenarios driven through the CLI menu over a real data file. */
class CampusPlanCliUndoAcceptanceTest {

    /** The date every scenario plans for. */
    private static final String DAY = "2026-11-03";

    /** Fresh temporary folder for each test, deleted afterwards. */
    @TempDir
    Path dir;

    /**
     * Opens the data file, types each line into the CLI, and returns everything it printed.
     * Every service shares one history, as in {@code Main}. Running this twice on the same
     * file is a restart, with a new, empty history.
     *
     * @param lines operator input, one entry per prompt
     * @return the complete CLI output
     */
    private String session(List<String> lines) {
        JsonDataStore store = JsonDataStore.open(dir.resolve("campusplan.json"),
                JsonRoomRepository.fromResource("/seed/rooms.json").findAll());
        CommandHistory history = new CommandHistory();
        StudentService students = new StudentService(store.students(), history);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        BufferedReader in = new BufferedReader(new StringReader(String.join("\n", lines) + "\n"));
        new CampusPlanCli(students, new RoomService(store.rooms()),
                new AvailabilityService(store.availability(), students, store.events(), history),
                new EventService(store.events(), students, history),
                new SchedulingService(store.events(), store.rooms(), store.availability(), store.closures(), history),
                new ClosureService(store.closures(), store.rooms(), store.events(), history),
                SeedLoader.NONE, history, in, new PrintStream(bytes, true, StandardCharsets.UTF_8)).run();
        return bytes.toString(StandardCharsets.UTF_8);
    }

    /**
     * Joins input lists into one session's input.
     *
     * @param parts input lines in order
     * @return the combined lines
     */
    @SafeVarargs
    private static List<String> input(List<String>... parts) {
        List<String> lines = new ArrayList<>();
        for (List<String> part : parts) {
            lines.addAll(part);
        }
        return lines;
    }

    /**
     * Input that adds students S001-S004, makes them free 13:00-15:00, and creates draft
     * E001 "Project meeting" for them: one day, 60 minutes, no features, minimum 3.
     *
     * @return the input lines
     */
    private static List<String> planning() {
        List<String> lines = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            lines.addAll(List.of("1", "Student " + i, "student" + i + "@campus.example"));
        }
        for (String id : List.of("S001", "S002", "S003", "S004")) {
            lines.addAll(List.of("7", id, DAY, "13:00", "15:00"));
        }
        lines.addAll(List.of("10", "Project meeting", "S001, S002, S003, S004", DAY, "", "60", "", "3"));
        return lines;
    }

    /**
     * The output printed from the last occurrence of {@code marker} up to the next menu.
     *
     * @param output complete CLI output
     * @param marker text known to appear
     * @return the output from the last {@code marker} to the following menu
     */
    private static String after(String output, String marker) {
        String rest = output.substring(output.lastIndexOf(marker));
        int menu = rest.indexOf("CampusPlan\n");
        return menu < 0 ? rest : rest.substring(0, menu);
    }

    @Test
    @DisplayName("Given the main menu, when it is shown, then it offers undo as option 19 and redo as option 20")
    void menuOffersUndoAndRedo() {
        String output = session(List.of("0"));

        assertTrue(output.contains("19. Undo last change"));
        assertTrue(output.contains("20. Redo last undone change"));
    }

    @Test
    @DisplayName("Given an added student, when the organizer undoes and then redoes, then the student disappears and comes back with the same ID")
    void undoAndRedoAddStudent() {
        String output = session(List.of(
                "1", "Farah Haddad", "Farah.Haddad@campus.example",
                "19",
                "3", "S001",
                "20",
                "3", "S001",
                "0"));

        assertTrue(output.contains("Undone: Add student S001 Farah Haddad"));
        assertTrue(output.contains("Error: No student with ID S001."));
        assertTrue(output.contains("Redone: Add student S001 Farah Haddad"));
        assertTrue(after(output, "ID:").contains("Name:  Farah Haddad"));
    }

    @Test
    @DisplayName("Given nothing has changed in this session, when undo or redo is chosen, then an Error line says there is nothing to undo or redo")
    void nothingToUndoOrRedo() {
        String output = session(List.of("19", "20", "0"));

        assertTrue(output.contains("Error: Nothing to undo."));
        assertTrue(output.contains("Error: Nothing to redo."));
    }

    @Test
    @DisplayName("Given an undone change, when the organizer makes a new change, then redo reports nothing to redo")
    void newChangeAfterUndoClearsRedo() {
        String output = session(List.of(
                "1", "Ada", "ada@campus.example",
                "1", "Grace", "grace@campus.example",
                "19",
                "1", "Alan", "alan@campus.example",
                "20",
                "4", "",
                "0"));

        assertTrue(output.contains("Undone: Add student S002 Grace"));
        assertTrue(output.contains("Created S002  Alan <alan@campus.example>"));
        assertTrue(output.contains("Error: Nothing to redo."));
        assertFalse(after(output, "Name or email contains").contains("Grace"));
    }

    @Test
    @DisplayName("Given a rejected change, when the organizer undoes, then the last successful change is undone instead")
    void failedOperationIsNotUndone() {
        String output = session(List.of(
                "1", "Ada", "ada@campus.example",
                "1", "Copy", "ADA@campus.example",
                "19",
                "0"));

        assertTrue(output.contains("Error: Email ada@campus.example is already used by another student."));
        assertTrue(output.contains("Undone: Add student S001 Ada"));
    }

    @Test
    @DisplayName("Given an exported roster, when the organizer undoes, then the change before the export is undone and the CSV file is kept")
    void exportIsNotUndone() {
        Path destination = dir.resolve("roster.csv");
        String output = session(input(planning(), List.of(
                "18", "E001", destination.toString(),
                "19",
                "0")));

        assertTrue(output.contains("Event roster exported successfully."));
        assertTrue(output.contains("Undone: Create draft event E001 Project meeting"));
        assertTrue(Files.exists(destination));
    }

    @Test
    @DisplayName("Given a scheduled event, when scheduling is undone and CampusPlan restarts, then the event is still a DRAFT and the old session's history is gone")
    void undoAfterSchedulingSurvivesRestart() {
        String first = session(input(planning(), List.of("15", "E001", "1", "19", "0")));
        assertTrue(first.contains("Scheduled E001 Project meeting in R03 Birch Study Room A, 2026-11-03 13:00-14:00."));
        assertTrue(first.contains("Undone: Schedule event E001 Project meeting in R03 on 2026-11-03 13:00-14:00"));

        String second = session(List.of("12", "E001", "19", "0"));

        String view = after(second, "ID:");
        assertTrue(view.contains("Status:             DRAFT"), view);
        assertFalse(view.contains("Room and time:"), view);
        assertTrue(second.contains("Error: Nothing to undo."));
    }

    @Test
    @DisplayName("Given a cancelled event, when the cancellation is undone, then it is SCHEDULED again in the same room and time")
    void undoCancellation() {
        String output = session(input(planning(), List.of(
                "15", "E001", "1",
                "16", "E001", "YES",
                "19",
                "12", "E001",
                "0")));

        assertTrue(output.contains("Undone: Cancel event E001 Project meeting"));
        String view = after(output, "ID:");
        assertTrue(view.contains("Status:             SCHEDULED"), view);
        assertTrue(view.contains("Room and time:      R03 Birch Study Room A, 2026-11-03 13:00-14:00"), view);
    }

    @Test
    @DisplayName("Given 21 changes in one session, when all are undone, then the data is empty again, and redoing them all restores every record")
    void undoesAndRedoesAllTwentyOneChanges() {
        List<String> undoAll = new ArrayList<>();
        List<String> redoAll = new ArrayList<>();
        // planning() makes 9 changes; 12 more students make 21.
        List<String> more = new ArrayList<>();
        for (int i = 5; i <= 16; i++) {
            more.addAll(List.of("1", "Student " + i, "student" + i + "@campus.example"));
        }
        for (int i = 0; i < 21; i++) {
            undoAll.add("19");
            redoAll.add("20");
        }
        String output = session(input(planning(), more, undoAll,
                List.of("19", "4", "", "13", "", ""), redoAll, List.of("20", "4", "", "12", "E001", "0")));

        assertTrue(output.contains("Undone: Add student S001 Student 1"));
        assertTrue(output.contains("Error: Nothing to undo."));
        assertTrue(output.contains("No students found."));
        assertTrue(output.contains("No events."));
        assertTrue(output.contains("Redone: Add student S016 Student 16"));
        assertTrue(output.contains("Error: Nothing to redo."));
        assertTrue(output.contains("S016  Student 16 <student16@campus.example>"));
        assertTrue(after(output, "ID:").contains("Status:             DRAFT"));
    }

    @Test
    @DisplayName("Given an accepted response that protects availability, when the response is undone, then the availability can be removed and the acceptance can no longer be redone over it")
    void undoResponseThroughMenu() {
        String output = session(input(planning(), List.of(
                "15", "E001", "1",
                "17", "E001", "S001", "accepted",
                "8", "S001", DAY, "13:00", "14:00",
                "19",
                "8", "S001", DAY, "13:00", "14:00",
                "20",
                "19",
                "17", "E001", "S001", "accepted",
                "12", "E001",
                "0")));

        assertTrue(output.contains("Error: Cannot remove availability for student S001; conflicts with accepted events: E001."));
        assertTrue(output.contains("Undone: Record ACCEPTED for student S001 on event E001 Project meeting"));
        assertTrue(output.contains("Error: Nothing to redo."));
        assertTrue(output.contains("Undone: Remove availability for S001 on 2026-11-03 13:00-14:00"));
        assertTrue(output.contains("Recorded ACCEPTED for student S001 on event E001."));
        String view = after(output, "ID:");
        assertTrue(view.contains("Accepted: 1"), view);
    }
}
