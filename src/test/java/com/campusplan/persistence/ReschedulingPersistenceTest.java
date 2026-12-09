
/*
 * ReschedulingPersistenceTest.java
 *
 * Integration tests for rescheduling history, replacement
 * persistence, migration and failed saves (CR-02).
 */
package com.campusplan.persistence;

import com.campusplan.application.StudentService;
import com.campusplan.application.command.CommandHistory;
import com.campusplan.application.scheduling.SchedulingService;
import com.campusplan.application.scheduling.Suggestion;
import com.campusplan.domain.Availability;
import com.campusplan.domain.AvailabilityInterval;
import com.campusplan.domain.Event;
import com.campusplan.domain.EventDetails;
import com.campusplan.domain.EventStatus;
import com.campusplan.domain.Room;
import com.campusplan.domain.RoomClosures;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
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

/** Tests CR-02 persistence using real temporary JSON files. */
class ReschedulingPersistenceTest {

    private static final LocalDate DAY =
            LocalDate.of(2026, 11, 2);

    private static final List<Room> CATALOGUE = List.of(
            new Room("R01", "Lab", 6, Set.of()),
            new Room("R02", "Hub", 6, Set.of()));

    @TempDir
    Path dir;

    private Path file() {
        return dir.resolve("campusplan.json");
    }

    private AvailabilityInterval slot(String start, String end) {
        return new AvailabilityInterval(
                DAY, LocalTime.parse(start), LocalTime.parse(end));
    }

    private JsonDataStore createStore() {
        JsonDataStore store = JsonDataStore.open(file(), CATALOGUE);

        StudentService students = new StudentService(store.students());

        students.create("Ada", "ada@example.com");
        students.create("Grace", "grace@example.com");
        students.create("Alan", "alan@example.com");

        for (String studentId : List.of("S001", "S002", "S003")) {
            store.availability().save(
                    Availability.empty(studentId)
                            .with(slot("13:00", "16:00")));
        }

        Event original = new Event("E001",
                new EventDetails("Meeting",
                        List.of("S001", "S002", "S003"),
                        DAY, DAY, 60, Set.of(), 2),
                EventStatus.SCHEDULED,
                Map.of("S001", ACCEPTED,
                        "S002", DECLINED,
                        "S003", PENDING),
                "R01", slot("13:00", "14:00"));

        store.events().save(original);

        return store;
    }

    private Event event(JsonDataStore store) {
        return store.events().findById("E001").orElseThrow();
    }

    private JsonDataStore reopen() {
        return JsonDataStore.open(file(), List.of());
    }

    private SchedulingService service(
            JsonDataStore store, CommandHistory history) {
        return new SchedulingService(
                store.events(),
                store.rooms(),
                store.availability(),
                store.closures(),
                history);
    }

    private Event replace(SchedulingService scheduling,
                          String roomId, AvailabilityInterval time) {
        Suggestion proposed = new Suggestion(
                roomId, time, List.of(), Map.of());

        return scheduling.confirmReplacement(
                scheduling.previewReplacement("E001", proposed));
    }

    @Test
    @DisplayName("A room-only replacement survives restart with responses preserved")
    void roomOnlyReplacementSurvivesRestart() {
        JsonDataStore store = createStore();
        Event original = event(store);

        Event replacement = replace(
                service(store, new CommandHistory()),
                "R02", original.slot());

        Event loaded = event(reopen());

        assertEquals(replacement, loaded);
        assertEquals(original.responses(), loaded.responses());
        assertEquals(1, loaded.history().size());
        assertEquals(original.roomId(),
                loaded.history().get(0).roomId());
        assertEquals(original.slot(),
                loaded.history().get(0).slot());
        assertEquals(original.responses(),
                loaded.history().get(0).responses());
    }

    @Test
    @DisplayName("A time change preserves old responses and saves reset responses")
    void timeChangeSurvivesRestart() {
        JsonDataStore store = createStore();
        Event original = event(store);

        Event replacement = replace(
                service(store, new CommandHistory()),
                "R02", slot("14:00", "15:00"));

        Event loaded = event(reopen());

        assertEquals(replacement, loaded);

        assertEquals(Map.of(
                "S001", PENDING,
                "S002", PENDING,
                "S003", PENDING), loaded.responses());

        assertEquals(original.responses(),
                loaded.history().get(0).responses());
    }

    @Test
    @DisplayName("Multiple replacements retain history in chronological order")
    void multipleHistoryEntriesSurviveRestart() {
        JsonDataStore store = createStore();
        Event original = event(store);

        SchedulingService scheduling =
                service(store, new CommandHistory());

        Event first = replace(scheduling,
                "R02", original.slot());

        Event second = replace(scheduling,
                "R01", slot("14:00", "15:00"));

        Event loaded = event(reopen());

        assertEquals(second, loaded);
        assertEquals(2, loaded.history().size());

        assertEquals(original.roomId(),
                loaded.history().get(0).roomId());
        assertEquals(original.slot(),
                loaded.history().get(0).slot());
        assertEquals(original.responses(),
                loaded.history().get(0).responses());

        assertEquals(first.roomId(),
                loaded.history().get(1).roomId());
        assertEquals(first.slot(),
                loaded.history().get(1).slot());
        assertEquals(first.responses(),
                loaded.history().get(1).responses());
    }

    @Test
    @DisplayName("Room closures and rescheduling history survive restart together")
    void closuresAndHistorySurviveRestart() {
        JsonDataStore store = createStore();
        Event original = event(store);

        RoomClosures closure = RoomClosures.empty("R01")
                .with(original.slot());

        store.closures().save(closure);

        SchedulingService scheduling =
                service(store, new CommandHistory());

        assertTrue(scheduling.needsReplan("E001"));

        Event replacement = replace(
                scheduling, "R02", original.slot());

        JsonDataStore reopened = reopen();

        assertEquals(replacement, event(reopened));
        assertEquals(List.of(closure),
                reopened.closures().findAll());

        assertFalse(service(reopened, new CommandHistory())
                .needsReplan("E001"));

        assertEquals("R01",
                event(reopened).history().get(0).roomId());
    }

    @Test
    @DisplayName("Undo and redo save the complete restored event to disk")
    void undoAndRedoSurviveRestart() {
        JsonDataStore store = createStore();
        Event original = event(store);

        CommandHistory history = new CommandHistory();

        Event replacement = replace(
                service(store, history),
                "R02", slot("14:00", "15:00"));

        assertEquals(replacement, event(reopen()));

        history.undo();

        assertEquals(original, event(reopen()));
        assertTrue(event(reopen()).history().isEmpty());

        history.redo();

        assertEquals(replacement, event(reopen()));
        assertEquals(1, event(reopen()).history().size());
    }

    @Test
    @DisplayName("Cancelling a rescheduled event retains its history after restart")
    void cancellationPreservesHistory() {
        JsonDataStore store = createStore();

        Event replacement = replace(
                service(store, new CommandHistory()),
                "R02", slot("14:00", "15:00"));

        Event cancelled = replacement.cancel();
        store.events().save(cancelled);

        Event loaded = event(reopen());

        assertEquals(cancelled, loaded);
        assertEquals(EventStatus.CANCELLED, loaded.status());
        assertNull(loaded.roomId());
        assertNull(loaded.slot());
        assertEquals(replacement.history(), loaded.history());
    }

    @Test
    @DisplayName("P2 migration preserves existing events and allows persistent rescheduling")
    void migratedP2FileSupportsRescheduling() throws IOException {
        Path sample = Path.of(
                "sample-data", "campusplan-p2.json");

        Files.copy(sample, file());

        byte[] originalBytes = Files.readAllBytes(file());

        JsonDataStore store = JsonDataStore.open(
                file(), CATALOGUE);

        Event original = event(store);

        assertEquals(EventStatus.SCHEDULED, original.status());

        assertTrue(store.events().findAll().stream()
                .allMatch(e -> e.history().isEmpty()));

        SchedulingService scheduling =
                service(store, new CommandHistory());

        var suggestions = scheduling.suggestReplacements("E001");

        assertFalse(suggestions.top().isEmpty());

        Event replacement = scheduling.confirmReplacement(
                scheduling.previewReplacement(
                        "E001", suggestions.top().get(0)));

        assertEquals(replacement, event(reopen()));

        assertEquals(original.responses(),
                event(reopen()).history().get(0).responses());

        assertArrayEquals(originalBytes, Files.readAllBytes(
                dir.resolve("campusplan.json.v2-backup")));

        assertTrue(Files.readString(file())
                .contains("\"formatVersion\" : 3"));

        assertArrayEquals(originalBytes, Files.readAllBytes(sample));
    }

    @Test
    @DisplayName("Malformed history is rejected without modifying the original file")
    void rejectsMalformedHistory() throws IOException {
        String template = """
                {
                  "formatVersion":3,
                  "rooms":[
                    {"id":"R01","name":"Lab","capacity":6,"features":[]},
                    {"id":"R02","name":"Hub","capacity":6,"features":[]}
                  ],
                  "students":[
                    {"id":"S001","name":"Ada","email":"ada@example.com"},
                    {"id":"S002","name":"Grace","email":"grace@example.com"}
                  ],
                  "availability":[],
                  "closures":[],
                  "events":[{
                    "id":"E001",
                    "title":"Meeting",
                    "inviteeIds":["S001","S002"],
                    "firstDay":"2026-11-02",
                    "lastDay":"2026-11-02",
                    "durationMinutes":60,
                    "requiredFeatures":[],
                    "minimumAttendance":2,
                    "status":"SCHEDULED",
                    "responses":{"S001":"PENDING","S002":"PENDING"},
                    "roomId":"R02",
                    "slot":{
                      "date":"2026-11-02",
                      "start":"14:00",
                      "end":"15:00"
                    },
                    "history":[%s]
                  }]
                }
                """;

        String validSlot = """
                {"date":"2026-11-02","start":"13:00","end":"14:00"}
                """;

        String validResponses = """
                {"S001":"ACCEPTED","S002":"DECLINED"}
                """;

        String[] invalidEntries = {
                "null",

                "{\"roomId\":\"R99\",\"slot\":" + validSlot
                        + ",\"responses\":" + validResponses + "}",

                "{\"roomId\":\"R01\",\"responses\":"
                        + validResponses + "}",

                "{\"roomId\":\"R01\",\"slot\":" + validSlot
                        + ",\"responses\":{\"S001\":\"ACCEPTED\"}}",

                "{\"roomId\":\"R01\",\"slot\":" + validSlot
                        + ",\"responses\":"
                        + "{\"S001\":null,\"S002\":\"DECLINED\"}}",

                "{\"roomId\":\"R01\",\"slot\":"
                        + "{\"date\":\"2026-13-40\","
                        + "\"start\":\"13:00\",\"end\":\"14:00\"},"
                        + "\"responses\":" + validResponses + "}"
        };

        for (String entry : invalidEntries) {
            Files.writeString(file(), template.formatted(entry));

            byte[] original = Files.readAllBytes(file());

            assertThrows(StorageException.class,
                    () -> JsonDataStore.open(file(), CATALOGUE),
                    entry);

            assertArrayEquals(original, Files.readAllBytes(file()));
        }
    }

    @Test
    @DisplayName("A failed replacement save leaves the event, file and command history unchanged")
    void failedReplacementSaveChangesNothing() throws IOException {
        JsonDataStore store = createStore();
        Event original = event(store);

        CommandHistory history = new CommandHistory();
        SchedulingService scheduling = service(store, history);

        var preview = scheduling.previewReplacement(
                "E001",
                new Suggestion("R02", slot("14:00", "15:00"),
                        List.of(), Map.of()));

        byte[] originalBytes = Files.readAllBytes(file());

        // Prevent the store from creating its temporary save file.
        Files.createDirectory(dir.resolve("campusplan.json.tmp"));

        assertThrows(StorageException.class,
                () -> scheduling.confirmReplacement(preview));

        assertEquals(original, event(store));
        assertEquals(original, event(reopen()));
        assertArrayEquals(originalBytes, Files.readAllBytes(file()));
        assertFalse(history.canUndo());
        assertFalse(history.canRedo());
    }
}
