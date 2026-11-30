/*
 * UndoRedoIntegrationTest.java
 *
 * Integration tests for FR-08: every kind of student, availability and event change made
 * through the services can be undone and redone against a real data file, and the restored
 * state is what is saved.
 */
package com.campusplan.application;

import com.campusplan.application.command.CommandHistory;
import com.campusplan.domain.Availability;
import com.campusplan.domain.AvailabilityInterval;
import com.campusplan.domain.Event;
import com.campusplan.domain.EventDetails;
import com.campusplan.domain.Room;
import com.campusplan.domain.RoomFeature;
import com.campusplan.domain.Student;
import com.campusplan.domain.ValidationException;
import com.campusplan.persistence.JsonDataStore;
import com.campusplan.persistence.StorageException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Undo and redo of student, availability and event changes over {@link JsonDataStore}. */
class UndoRedoIntegrationTest {

    /** Date used for availability and events. */
    private static final LocalDate DAY = LocalDate.of(2026, 11, 3);

    /** A one-room catalogue. */
    private static final List<Room> CATALOGUE = List.of(new Room("R01", "Lab", 10, Set.of(RoomFeature.WHITEBOARD)));

    /** Fresh temporary folder for each test, deleted afterwards. */
    @TempDir
    Path dir;

    /** The store under test. */
    private JsonDataStore store;

    /** The shared history, as wired in {@code Main}. */
    private CommandHistory history;

    /** Student workflows. */
    private StudentService students;

    /** Availability workflows. */
    private AvailabilityService availability;

    /** Event workflows. */
    private EventService events;

    /** Opens an empty store with every service sharing one history. */
    @BeforeEach
    void setUp() {
        store = JsonDataStore.open(file(), CATALOGUE);
        history = new CommandHistory();
        students = new StudentService(store.students(), history);
        availability = new AvailabilityService(store.availability(), students, store.events(), history);
        events = new EventService(store.events(), students, history);
    }

    /** @return the data file */
    private Path file() {
        return dir.resolve("campusplan.json");
    }

    /** @return the data file opened again, as after a restart */
    private JsonDataStore reopened() {
        return JsonDataStore.open(file(), CATALOGUE);
    }

    /**
     * An interval on {@link #DAY}.
     *
     * @param start start time, such as {@code "13:00"}
     * @param end   end time, such as {@code "15:00"}
     * @return the interval
     */
    private static AvailabilityInterval at(String start, String end) {
        return new AvailabilityInterval(DAY, LocalTime.parse(start), LocalTime.parse(end));
    }

    /**
     * Adds availability on {@link #DAY}.
     *
     * @param id    student ID
     * @param start start time
     * @param end   end time
     */
    private void addFree(String id, String start, String end) {
        availability.add(id, DAY, LocalTime.parse(start), LocalTime.parse(end));
    }

    /**
     * Draft details for the given invitees on {@link #DAY}: 60 minutes, minimum 2.
     *
     * @param title    the title
     * @param invitees the invitee IDs
     * @return the details
     */
    private static EventDetails details(String title, List<String> invitees) {
        return new EventDetails(title, invitees, DAY, DAY, 60, Set.of(), 2);
    }

    /** Everything stored, for comparing whole states. */
    private record State(List<Student> students, List<Availability> availability, List<Event> events) {
    }

    /**
     * Captures everything stored in a store.
     *
     * @param s the store
     * @return its students, availability and events
     */
    private static State state(JsonDataStore s) {
        return new State(s.students().findAll(), s.availability().findAll(), s.events().findAll());
    }

    @Test
    @DisplayName("Given a new student, when the change is undone, then the student is gone from the file and the next student reuses the ID")
    void undoAddStudent() {
        Student ada = students.create("Ada Lovelace", "ada@campus.example");
        students.create("Grace Hopper", "grace@campus.example");

        assertEquals("Add student S002 Grace Hopper", history.undo());

        assertEquals(List.of(ada), store.students().findAll());
        assertEquals(List.of(ada), reopened().students().findAll());
        assertEquals("S002", students.create("Alan Turing", "alan@campus.example").id());
    }

    @Test
    @DisplayName("Given an edited student, when undone and then redone, then the old details and then the new details are saved with the same ID")
    void undoAndRedoEditStudent() {
        Student ada = students.create("Ada", "ada@campus.example");
        Student edited = students.edit("S001", "Ada Lovelace", "ada.l@campus.example");

        assertEquals("Edit student S001 Ada Lovelace", history.undo());
        assertEquals(Optional.of(ada), reopened().students().findById("S001"));

        assertEquals("Edit student S001 Ada Lovelace", history.redo());
        assertEquals(Optional.of(edited), reopened().students().findById("S001"));
    }

    @Test
    @DisplayName("Given an edit that changes nothing, when undo is chosen, then the change before it is undone instead")
    void unchangedEditIsNotRecorded() {
        students.create("Ada", "ada@campus.example");
        students.edit("S001", "Ada", "ADA@campus.example");

        assertEquals("Add student S001 Ada", history.undo());
        assertFalse(history.canUndo());
    }

    @Test
    @DisplayName("Given a rejected change, when undo is chosen, then the last successful change is undone and the rejection never entered the history")
    void failedOperationIsNotRecorded() {
        students.create("Ada", "ada@campus.example");
        students.create("Grace", "grace@campus.example");
        history.undo();

        assertThrows(ValidationException.class, () -> students.create("Copy", "ada@campus.example"));
        assertThrows(ValidationException.class, () -> students.edit("S099", "Nobody", "no@campus.example"));
        assertThrows(ValidationException.class, () -> availability.add("S001", DAY, LocalTime.of(7, 0), LocalTime.of(9, 0)));

        // The rejections were not changes, so the undone change can still be redone.
        assertEquals("Add student S002 Grace", history.redo());
        assertEquals("Add student S002 Grace", history.undo());
        assertEquals("Add student S001 Ada", history.undo());
        assertFalse(history.canUndo());
    }

    @Test
    @DisplayName("Given a student's first availability, when undone, then the student has no stored availability again")
    void undoFirstAvailability() {
        students.create("Ada", "ada@campus.example");
        addFree("S001", "13:00", "15:00");

        assertEquals("Add availability for S001 on 2026-11-03 13:00-15:00", history.undo());

        assertEquals(Optional.empty(), store.availability().findByStudentId("S001"));
        assertEquals(List.of(), reopened().availability().findAll());
    }

    @Test
    @DisplayName("Given merged and split availability, when each change is undone, then the intervals before it come back exactly")
    void undoMergeAndSplit() {
        students.create("Ada", "ada@campus.example");
        addFree("S001", "13:00", "15:00");
        addFree("S001", "15:00", "17:00");
        availability.remove("S001", DAY, LocalTime.of(14, 0), LocalTime.of(15, 0));
        assertEquals(List.of(at("13:00", "14:00"), at("15:00", "17:00")), availability.get("S001"));

        assertEquals("Remove availability for S001 on 2026-11-03 14:00-15:00", history.undo());
        assertEquals(List.of(at("13:00", "17:00")), availability.get("S001"));

        assertEquals("Add availability for S001 on 2026-11-03 15:00-17:00", history.undo());
        assertEquals(List.of(at("13:00", "15:00")), availability.get("S001"));
        assertEquals(List.of(at("13:00", "15:00")),
                reopened().availability().findByStudentId("S001").orElseThrow().intervals());
    }

    @Test
    @DisplayName("Given availability that is already covered, when added, then nothing changes and nothing is recorded")
    void coveredAvailabilityIsNotRecorded() {
        students.create("Ada", "ada@campus.example");
        addFree("S001", "13:00", "17:00");
        addFree("S001", "13:30", "14:00");

        assertEquals("Add availability for S001 on 2026-11-03 13:00-17:00", history.undo());
    }

    @Test
    @DisplayName("Given a created and then edited draft, when both are undone and redone, then the event goes back to each saved version")
    void undoAndRedoEventChanges() {
        students.create("Ada", "ada@campus.example");
        students.create("Grace", "grace@campus.example");
        students.create("Alan", "alan@campus.example");
        Event created = events.create(details("Project meeting", List.of("S001", "S002")));
        Event edited = events.edit("E001", details("Project meeting", List.of("S001", "S002", "S003")));

        assertEquals("Edit draft event E001 Project meeting", history.undo());
        assertEquals(Optional.of(created), reopened().events().findById("E001"));

        assertEquals("Create draft event E001 Project meeting", history.undo());
        assertEquals(List.of(), reopened().events().findAll());

        history.redo();
        history.redo();
        assertEquals(List.of(edited), reopened().events().findAll());
    }

    @Test
    @DisplayName("Given 20 mixed changes, when all are undone, then the file is back to empty, and redoing all gives the same state again")
    void undoesAndRedoesTwentyMixedOperations() {
        for (int i = 1; i <= 6; i++) {
            students.create("Student " + i, "student" + i + "@campus.example");          // 6 changes
        }
        for (int i = 1; i <= 6; i++) {
            addFree(String.format("S%03d", i), "13:00", "15:00");                       // 12
        }
        students.edit("S001", "Ada Lovelace", "ada@campus.example");                    // 13
        availability.remove("S002", DAY, LocalTime.of(14, 0), LocalTime.of(15, 0));     // 14
        events.create(details("Meeting A", List.of("S001", "S002")));                   // 15
        events.create(details("Meeting B", List.of("S003", "S004")));                   // 16
        events.edit("E001", details("Meeting A2", List.of("S001", "S002", "S005")));    // 17
        addFree("S006", "16:00", "18:00");                                              // 18
        students.edit("S006", "Student Six", "six@campus.example");                      // 19
        events.edit("E002", details("Meeting B2", List.of("S003", "S004")));            // 20
        State full = state(store);

        int undone = 0;
        while (history.canUndo()) {
            history.undo();
            undone++;
        }
        assertEquals(20, undone);
        assertEquals(new State(List.of(), List.of(), List.of()), state(reopened()));

        while (history.canRedo()) {
            history.redo();
        }
        assertEquals(full, state(store));
        assertEquals(full, state(reopened()));
    }

    @Test
    @DisplayName("Given a change was undone, when the application restarts, then the restored state is loaded (saving after undo persists it)")
    void savingAfterUndoPersistsRestoredState() {
        students.create("Ada", "ada@campus.example");
        students.edit("S001", "Ada Lovelace", "ada@campus.example");
        history.undo();

        JsonDataStore restarted = reopened();

        assertEquals(List.of(new Student("S001", "Ada", "ada@campus.example")), restarted.students().findAll());
    }

    @Test
    @DisplayName("Given an undo whose save fails, when it is reported, then the file and data are unchanged and the undo can be retried")
    void failedUndoSaveChangesNothing() throws IOException {
        students.create("Ada", "ada@campus.example");
        students.edit("S001", "Ada Lovelace", "ada@campus.example");
        byte[] saved = Files.readAllBytes(file());
        List<Student> before = store.students().findAll();
        // A directory where the temporary file should go makes the next write fail.
        Path blocker = Files.createDirectory(dir.resolve("campusplan.json.tmp"));

        assertThrows(StorageException.class, history::undo);

        assertArrayEquals(saved, Files.readAllBytes(file()));
        assertEquals(before, store.students().findAll());
        assertTrue(history.canUndo());
        assertFalse(history.canRedo());

        Files.delete(blocker);
        assertEquals("Edit student S001 Ada Lovelace", history.undo());
        assertEquals("Ada", reopened().students().findById("S001").orElseThrow().name());
    }

    @Test
    @DisplayName("Given a create whose undo fails to save, when it is reported, then the record is still stored in its place")
    void failedUndoOfCreateKeepsRecord() throws IOException {
        students.create("Ada", "ada@campus.example");
        students.create("Grace", "grace@campus.example");
        List<Student> before = new ArrayList<>(store.students().findAll());
        Files.createDirectory(dir.resolve("campusplan.json.tmp"));

        assertThrows(StorageException.class, history::undo);

        assertEquals(before, store.students().findAll());
    }
}
