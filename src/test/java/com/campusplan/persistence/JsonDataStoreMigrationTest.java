/*
 * JsonDataStoreMigrationTest.java
 *
 * Integration tests for loading data files from earlier releases (CR-01, AC-16):
 * the retained P2 file loads unchanged, is saved as version 3, and is backed up first.
 */
package com.campusplan.persistence;

import com.campusplan.application.StudentService;
import com.campusplan.domain.AvailabilityInterval;
import com.campusplan.domain.RoomClosures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Migration of format version 1 and 2 files by {@link JsonDataStore}. */
class JsonDataStoreMigrationTest {

    /** The data file saved by the P2 release, never modified by these tests. */
    private static final Path P2_FILE = Path.of("sample-data", "campusplan-p2.json");

    /** A closure of R01 overlapping E001 (13:00-15:00) in the P2 file. */
    private static final RoomClosures R01_CLOSED = RoomClosures.empty("R01")
            .with(new AvailabilityInterval(LocalDate.of(2026, 11, 2), LocalTime.of(14, 0), LocalTime.of(16, 0)));

    /** Fresh temporary folder for each test, deleted afterwards. */
    @TempDir
    Path dir;

    /** The data file inside {@link #dir}. */
    private Path file() {
        return dir.resolve("campusplan.json");
    }

    /** The first backup of a version 2 file. */
    private Path v2Backup() {
        return dir.resolve("campusplan.json.v2-backup");
    }

    /** Copies the retained P2 file into {@link #dir} as the data file and returns its bytes. */
    private byte[] copyP2File() throws IOException {
        Files.copy(P2_FILE, file());
        return Files.readAllBytes(file());
    }

    /** Names of every backup file in {@link #dir}. */
    private List<String> backups() throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(f -> f.getFileName().toString()).filter(n -> n.contains("-backup")).sorted().toList();
        }
    }

    /** The data file's text. */
    private String text() throws IOException {
        return Files.readString(file(), StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("AC-16.1, AC-16.13: Given the P2 file, when it is opened, changed and reopened, then every record keeps its IDs and values, closures start empty and the file is version 3 with empty history")
    void p2FileMigratesWithoutLosingData() throws IOException {
        copyP2File();
        JsonDataStore original = JsonDataStore.open(P2_FILE, List.of());

        JsonDataStore migrated = JsonDataStore.open(file(), List.of());
        assertEquals(List.of(), migrated.closures().findAll());
        migrated.closures().save(R01_CLOSED);
        JsonDataStore reopened = JsonDataStore.open(file(), List.of());

        for (JsonDataStore store : List.of(migrated, reopened)) {
            assertEquals(original.rooms().findAll(), store.rooms().findAll());
            assertEquals(original.students().findAll(), store.students().findAll());
            assertEquals(original.availability().findAll(), store.availability().findAll());
            assertEquals(original.events().findAll(), store.events().findAll());
        }
        assertEquals(List.of(R01_CLOSED), reopened.closures().findAll());
        assertTrue(text().contains("\"formatVersion\" : 3"));
        int events = original.events().findAll().size();
        assertEquals(events, text().split("\"history\" : \\[ ]", -1).length - 1, "every event has empty history");
    }

    @Test
    @DisplayName("AC-16.2: Given the P2 file, when it is opened and nothing is changed, then the file is byte-for-byte unchanged and no backup exists")
    void openingWithoutChangeWritesNothing() throws IOException {
        byte[] before = copyP2File();

        JsonDataStore.open(file(), List.of());

        assertArrayEquals(before, Files.readAllBytes(file()));
        assertEquals(List.of(), backups());
    }

    @Test
    @DisplayName("AC-16.3, AC-16.4: Given the P2 file, when the first change is saved, then the backup holds the original bytes; a second change makes no second backup")
    void firstSaveBacksUpOriginalOnce() throws IOException {
        byte[] before = copyP2File();
        JsonDataStore store = JsonDataStore.open(file(), List.of());

        store.closures().save(R01_CLOSED);
        assertArrayEquals(before, Files.readAllBytes(v2Backup()));
        new StudentService(store.students()).create("Alan", "alan@example.com");

        assertEquals(List.of("campusplan.json.v2-backup"), backups());
        assertArrayEquals(before, Files.readAllBytes(v2Backup()));
        assertTrue(text().contains("\"formatVersion\" : 3"));
    }

    @Test
    @DisplayName("AC-16.5: Given an earlier backup with the same name, when the P2 file is migrated, then that backup is kept and the new one gets a timestamp")
    void existingBackupIsNeverReplaced() throws IOException {
        byte[] before = copyP2File();
        Files.writeString(v2Backup(), "an earlier backup");

        JsonDataStore.open(file(), List.of()).closures().save(R01_CLOSED);

        List<String> backups = backups();
        assertEquals(2, backups.size(), backups.toString());
        assertEquals("an earlier backup", Files.readString(v2Backup()));
        assertTrue(backups.get(1).matches("campusplan\\.json\\.v2-backup-\\d{8}-\\d{6}"), backups.get(1));
        assertArrayEquals(before, Files.readAllBytes(dir.resolve(backups.get(1))));
    }

    @Test
    @DisplayName("AC-16.6: Given a version 1 file from P1, when the first change is saved, then it is backed up as v1-backup and saved as version 3")
    void versionOneFileIsBackedUp() throws IOException {
        Files.writeString(file(), """
                {"formatVersion":1,"rooms":[],"availability":[],"events":[],
                 "students":[{"id":"S001","name":"Ada","email":"ada@example.com"}]}""");
        byte[] before = Files.readAllBytes(file());

        new StudentService(JsonDataStore.open(file(), List.of()).students()).create("Grace", "grace@example.com");

        assertEquals(List.of("campusplan.json.v1-backup"), backups());
        assertArrayEquals(before, Files.readAllBytes(dir.resolve("campusplan.json.v1-backup")));
        assertTrue(text().contains("\"formatVersion\" : 3"));
    }

    @Test
    @DisplayName("AC-16.7: Given a version 3 file, when a change is saved, then no backup is made")
    void currentVersionIsNotBackedUp() throws IOException {
        copyP2File();
        JsonDataStore.open(file(), List.of()).closures().save(R01_CLOSED);
        Files.delete(v2Backup());

        new StudentService(JsonDataStore.open(file(), List.of()).students()).create("Alan", "alan@example.com");

        assertEquals(List.of(), backups());
    }

    @Test
    @DisplayName("AC-16.8: Given the original can't be copied for the backup, when the first change is saved, then an error is raised, nothing is written and the change is not applied")
    void failedBackupSavesNothing() throws IOException {
        copyP2File();
        JsonDataStore store = JsonDataStore.open(file(), List.of());
        // With the original gone, the copy to the backup fails.
        Files.delete(file());

        StorageException e = assertThrows(StorageException.class, () -> store.closures().save(R01_CLOSED));

        assertTrue(e.getMessage().contains("Could not back up"), e.getMessage());
        assertEquals(List.of(), store.closures().findAll());
        assertFalse(Files.exists(file()));
        assertEquals(List.of(), backups());
    }

    @Test
    @DisplayName("AC-16.9: Given a copy of the P2 file cut off halfway, when the store is opened, then it is reported as corrupt naming the file, and the file is unchanged with no backup")
    void damagedP2FileIsRefusedUnchanged() throws IOException {
        byte[] whole = Files.readAllBytes(P2_FILE);
        Files.write(file(), Arrays.copyOf(whole, whole.length / 2));
        byte[] before = Files.readAllBytes(file());

        StorageException e = assertThrows(StorageException.class, () -> JsonDataStore.open(file(), List.of()));

        assertTrue(e.getMessage().contains("campusplan.json is corrupt"), e.getMessage());
        assertArrayEquals(before, Files.readAllBytes(file()));
        assertEquals(List.of(), backups());
    }

    @Test
    @DisplayName("AC-16.11: Given a version 4 file, when the store is opened, then it is refused as newer and the file is not changed")
    void newerVersionIsRefused() throws IOException {
        Files.writeString(file(), "{\"formatVersion\":4,\"rooms\":[],\"students\":[],\"availability\":[],\"events\":[]}");
        byte[] before = Files.readAllBytes(file());

        StorageException e = assertThrows(StorageException.class, () -> JsonDataStore.open(file(), List.of()));

        assertTrue(e.getMessage().contains("unsupported format version 4; expected 1 to 3."), e.getMessage());
        assertArrayEquals(before, Files.readAllBytes(file()));
    }

    @Test
    @DisplayName("AC-16.12: Given no data file, when a version 1 sample is loaded as seed data, then it is saved as version 3 with no backup")
    void seedDataIsNotBackedUp() throws IOException {
        JsonDataStore store = JsonDataStore.open(file(), List.of());

        try (InputStream seed = Files.newInputStream(Path.of("sample-data", "campusplan-sample.json"))) {
            store.loadSeed(seed);
        }

        assertTrue(text().contains("\"formatVersion\" : 3"));
        assertEquals(List.of(), backups());
    }
}
