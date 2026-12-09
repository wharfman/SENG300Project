/*
 * JsonDataStore.java
 *
 * Persistence-layer file storage: keeps rooms, students, availability, room closures and
 * events in one UTF-8 JSON file and exposes them through the repository interfaces.
 */
package com.campusplan.persistence;

import com.campusplan.domain.AttendanceResponse;
import com.campusplan.domain.Availability;
import com.campusplan.domain.AvailabilityInterval;
import com.campusplan.domain.Event;
import com.campusplan.domain.EventDetails;
import com.campusplan.domain.EventStatus;
import com.campusplan.domain.Room;
import com.campusplan.domain.RoomClosures;
import com.campusplan.domain.RoomFeature;
import com.campusplan.domain.Student;
import com.campusplan.domain.ValidationException;
import com.campusplan.domain.ReschedulingHistoryEntry;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * All application data in one UTF-8 JSON file. Every change is written straight to disk.
 *
 * <ul>
 *   <li>A missing file means an empty application: no students, availability, or events,
 *       and rooms from the built-in catalogue. No file is created until the first save.</li>
 *   <li>A file that cannot be parsed, has an unknown format version, or breaks a rule
 *       (invalid record, duplicate ID, reference to an unknown student or room) is reported as a
 *       {@link StorageException} and is never overwritten. The operator may {@link #setAside set it aside}.</li>
 *   <li>A save writes a temporary file and then moves it over the old one, so a failed save
 *       leaves the previous file intact. The change is also undone in memory and a
 *       {@link StorageException} is thrown.</li>
 *   <li>A file written by an earlier release loads without changes. Before the first save over it,
 *       the original is copied to {@code <file>.v<old version>-backup}; if that copy fails, nothing is saved.</li>
 * </ul>
 */
public class JsonDataStore {

    /**
     * Version written to every data file. Version 2 adds the room and time of scheduled events.
     * Version 3 adds room closures and each event's rescheduling history (CR-01). Version 1 and 2
     * files still load, with no closures and empty history.
     */
    public static final int FORMAT_VERSION = 3;

    /** Oldest version that can still be loaded. */
    private static final int OLDEST_FORMAT_VERSION = 1;

    /** Shared Jackson mapper; thread-safe once configured. */
    private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    /** The data file. */
    private final Path file;

    /** The room catalogue. */
    private List<Room> rooms;

    /** Students keyed by ID, in insertion order. */
    private final Map<String, Student> students = new LinkedHashMap<>();

    /** Availability keyed by student ID, in insertion order. */
    private final Map<String, Availability> availability = new LinkedHashMap<>();

    /** Room closures keyed by room ID, in insertion order. */
    private final Map<String, RoomClosures> closures = new LinkedHashMap<>();

    /** Events keyed by ID, in insertion order. */
    private final Map<String, Event> events = new LinkedHashMap<>();

    /**
     * Format version of the loaded file while it still needs a backup before its first save in
     * {@link #FORMAT_VERSION}; 0 once backed up, or if the file was already current or did not exist.
     */
    private int backupVersion;

    /**
     * Creates a store over already-validated data.
     *
     * @param file          the data file
     * @param data          the contents to start with
     * @param backupVersion version of an older file to back up before the first save, or 0
     */
    private JsonDataStore(Path file, Contents data, int backupVersion) {
        this.file = file;
        this.backupVersion = backupVersion;
        replaceWith(data);
    }

    /**
     * Opens the data file, or starts empty if it does not exist.
     *
     * @param file      path of the data file
     * @param catalogue rooms to use when the file does not exist yet
     * @return the opened store
     * @throws StorageException if the file exists but cannot be read or is corrupt; the file is left unchanged
     */
    public static JsonDataStore open(Path file, List<Room> catalogue) {
        if (!Files.exists(file)) {
            return new JsonDataStore(file, new Contents(catalogue, List.of(), List.of(), List.of(), List.of()), 0);
        }
        try (InputStream in = Files.newInputStream(file)) {
            String source = "Data file " + file;
            DataFileJson json = parse(in, source);
            int version = json.formatVersion() < FORMAT_VERSION ? json.formatVersion() : 0;
            return new JsonDataStore(file, validate(json, source), version);
        } catch (IOException e) {
            throw new StorageException("Could not read data file " + file + ": " + e.getMessage(), e);
        }
    }

    /**
     * Renames an unusable data file so the application can start empty, keeping its contents
     * for later repair. The new name adds {@code .corrupt-<timestamp>}, so earlier set-aside files are never replaced.
     *
     * @param file the data file to set aside
     * @return where the file now is
     * @throws StorageException if the file cannot be renamed; it is then left where it was
     */
    public static Path setAside(Path file) {
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path target = file.resolveSibling(file.getFileName() + ".corrupt-" + stamp);
        for (int n = 2; Files.exists(target); n++) {
            target = file.resolveSibling(file.getFileName() + ".corrupt-" + stamp + "-" + n);
        }
        try {
            return Files.move(file, target);
        } catch (IOException e) {
            throw new StorageException("Could not set aside " + file + ": " + e.getMessage(), e);
        }
    }

    /**
     * Whether there are no students, availability, closures, or events. Rooms do not count, and neither does
     * a room whose closures have all been removed.
     *
     * @return true if the application has no data of its own yet
     */
    public boolean isEmpty() {
        return students.isEmpty() && availability.isEmpty() && events.isEmpty()
                && closures.values().stream().allMatch(c -> c.intervals().isEmpty());
    }

    /**
     * Replaces the contents of an empty store with seed data and saves it.
     *
     * @param seed UTF-8 JSON in the data file format; the stream is not closed
     * @throws ValidationException if the store is not empty
     * @throws StorageException    if the seed data is corrupt or cannot be saved; the store is unchanged
     */
    public void loadSeed(InputStream seed) {
        if (!isEmpty()) {
            throw new ValidationException("Seed data can only be loaded into an empty application.");
        }
        Contents loaded = validate(parse(seed, "Seed data"), "Seed data");
        Contents previous = snapshot();
        replaceWith(loaded);
        try {
            persist();
        } catch (StorageException e) {
            replaceWith(previous);
            throw e;
        }
    }

    /** @return the room catalogue */
    public RoomRepository rooms() {
        return () -> rooms;
    }

    /** @return student storage backed by this file */
    public StudentRepository students() {
        return new StudentRepository() {
            @Override
            public List<Student> findAll() {
                return List.copyOf(students.values());
            }

            @Override
            public Optional<Student> findById(String id) {
                return Optional.ofNullable(students.get(id));
            }

            @Override
            public void save(Student student) {
                saveInto(students, student.id(), student);
            }

            @Override
            public void delete(String id) {
                deleteFrom(students, id);
            }
        };
    }

    /** @return availability storage backed by this file */
    public AvailabilityRepository availability() {
        return new AvailabilityRepository() {
            @Override
            public List<Availability> findAll() {
                return List.copyOf(availability.values());
            }

            @Override
            public Optional<Availability> findByStudentId(String studentId) {
                return Optional.ofNullable(availability.get(studentId));
            }

            @Override
            public void save(Availability entry) {
                saveInto(availability, entry.studentId(), entry);
            }

            @Override
            public void delete(String studentId) {
                deleteFrom(availability, studentId);
            }
        };
    }

    /** @return room closure storage backed by this file */
    public ClosureRepository closures() {
        return new ClosureRepository() {
            @Override
            public List<RoomClosures> findAll() {
                return List.copyOf(closures.values());
            }

            @Override
            public Optional<RoomClosures> findByRoomId(String roomId) {
                return Optional.ofNullable(closures.get(roomId));
            }

            @Override
            public void save(RoomClosures entry) {
                saveInto(closures, entry.roomId(), entry);
            }

            @Override
            public void delete(String roomId) {
                deleteFrom(closures, roomId);
            }
        };
    }

    /** @return event storage backed by this file */
    public EventRepository events() {
        return new EventRepository() {
            @Override
            public List<Event> findAll() {
                return List.copyOf(events.values());
            }

            @Override
            public Optional<Event> findById(String id) {
                return Optional.ofNullable(events.get(id));
            }

            @Override
            public void save(Event event) {
                saveInto(events, event.id(), event);
            }

            @Override
            public void delete(String id) {
                deleteFrom(events, id);
            }
        };
    }

    /**
     * Stores a value and writes the file; on failure the previous value is restored.
     *
     * @param map   the collection being changed
     * @param key   the record's key
     * @param value the new record
     * @param <T>   record type
     * @throws StorageException if the file cannot be written
     */
    private <T> void saveInto(Map<String, T> map, String key, T value) {
        if (value.equals(map.get(key))) {
            return; // Nothing changed, so the file is not rewritten.
        }
        T previous = map.put(key, value);
        try {
            persist();
        } catch (StorageException e) {
            if (previous == null) {
                map.remove(key);
            } else {
                map.put(key, previous);
            }
            throw e;
        }
    }

    /**
     * Removes a record and writes the file; on failure the previous contents are restored.
     *
     * @param map the collection being changed
     * @param key the record's key
     * @param <T> record type
     * @throws StorageException if the file cannot be written
     */
    private <T> void deleteFrom(Map<String, T> map, String key) {
        if (!map.containsKey(key)) {
            return; // Nothing to remove, so the file is not rewritten.
        }
        // A snapshot puts the record back in its original position if the write fails.
        Contents previous = snapshot();
        map.remove(key);
        try {
            persist();
        } catch (StorageException e) {
            replaceWith(previous);
            throw e;
        }
    }

    /**
     * Writes all data to a temporary file, then moves it over the data file. A file from an earlier
     * release is backed up first.
     *
     * @throws StorageException if the backup, writing or moving fails; the previous data file is kept
     */
    private void persist() {
        backUpOlderVersion();
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            // writeValueAsBytes always encodes as UTF-8.
            Files.write(temp, MAPPER.writeValueAsBytes(toJson(snapshot())));
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            deleteTempQuietly(temp);
            throw new StorageException("Could not save data to " + file + ": " + e.getMessage()
                    + ". The previous saved data was kept.", e);
        }
    }

    /**
     * Copies a data file written by an earlier release to {@code <file>.v<version>-backup}, once, before it is
     * first overwritten. An existing backup is never replaced: the new one gets a timestamp added to its name.
     *
     * @throws StorageException if the copy fails; the data file is not changed
     */
    private void backUpOlderVersion() {
        if (backupVersion == 0) {
            return;
        }
        String name = file.getFileName() + ".v" + backupVersion + "-backup";
        Path backup = file.resolveSibling(name);
        if (Files.exists(backup)) {
            String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
            backup = file.resolveSibling(name + "-" + stamp);
            for (int n = 2; Files.exists(backup); n++) {
                backup = file.resolveSibling(name + "-" + stamp + "-" + n);
            }
        }
        try {
            Files.copy(file, backup, StandardCopyOption.COPY_ATTRIBUTES);
        } catch (IOException e) {
            throw new StorageException("Could not back up " + file + " before saving it in the new format: "
                    + e.getMessage() + ". The data file was not changed.", e);
        }
        backupVersion = 0;
    }

    /**
     * Removes a leftover temporary file, ignoring errors. Leaves anything that is not a regular file alone.
     *
     * @param temp the temporary file
     */
    private static void deleteTempQuietly(Path temp) {
        try {
            if (Files.isRegularFile(temp)) {
                Files.delete(temp);
            }
        } catch (IOException ignored) {
            // The next save overwrites it anyway.
        }
    }

    /** @return a copy of the current contents */
    private Contents snapshot() {
        return new Contents(rooms, List.copyOf(students.values()), List.copyOf(availability.values()),
                List.copyOf(closures.values()), List.copyOf(events.values()));
    }

    /**
     * Replaces every collection with the given contents.
     *
     * @param data the new contents
     */
    private void replaceWith(Contents data) {
        rooms = List.copyOf(data.rooms());
        students.clear();
        data.students().forEach(s -> students.put(s.id(), s));
        availability.clear();
        data.availability().forEach(a -> availability.put(a.studentId(), a));
        closures.clear();
        data.closures().forEach(c -> closures.put(c.roomId(), c));
        events.clear();
        data.events().forEach(e -> events.put(e.id(), e));
    }

    /**
     * Parses data in the file format and checks its version.
     *
     * @param in     UTF-8 JSON; not closed
     * @param source what is being read, for error messages, such as "Data file campusplan.json"
     * @return the parsed file
     * @throws StorageException if the JSON is malformed or the version is unknown
     */
    private static DataFileJson parse(InputStream in, String source) {
        DataFileJson json;
        try {
            json = MAPPER.readValue(in, DataFileJson.class);
        } catch (JsonProcessingException e) {
            // Also covers a ValidationException thrown by a record constructor during parsing.
            String where = e.getLocation() == null ? ""
                    : " at line " + e.getLocation().getLineNr() + ", column " + e.getLocation().getColumnNr();
            throw new StorageException(source + " is corrupt" + where + ": " + e.getOriginalMessage(), e);
        } catch (IOException e) {
            throw new StorageException("Could not read " + source + ": " + e.getMessage(), e);
        }
        if (json == null) {
            throw new StorageException(source + " is corrupt: expected a JSON object.");
        }
        if (json.formatVersion() < OLDEST_FORMAT_VERSION || json.formatVersion() > FORMAT_VERSION) {
            throw new StorageException(source + " has unsupported format version " + json.formatVersion()
                    + "; expected " + OLDEST_FORMAT_VERSION + " to " + FORMAT_VERSION + ".");
        }
        return json;
    }

    /**
     * Converts a parsed file into domain records and checks every rule.
     *
     * @param json   the parsed file
     * @param source what was read, for error messages
     * @return the validated contents
     * @throws StorageException if a rule is broken
     */
    private static Contents validate(DataFileJson json, String source) {
        try {
            Contents data = fromJson(json);
            checkConsistent(data);
            return data;
        } catch (ValidationException | DateTimeParseException | StorageException e) {
            throw new StorageException(source + " is corrupt: " + e.getMessage(), e);
        }
    }

    /**
     * Checks rules that span records: unique IDs and emails,
     * references to existing students, and scheduled events,
     * closures and rescheduling history in existing rooms.
     *
     * @param data the parsed contents
     * @throws StorageException naming the first problem found
     */
    private static void checkConsistent(Contents data) {
        JsonRoomRepository.checkUnique(data.rooms());
        Set<String> roomIds = data.rooms().stream().map(Room::id).collect(Collectors.toSet());
        Set<String> studentIds = unique(data.students(), Student::id, "student ID");
        unique(data.students(), Student::email, "student email");
        unique(data.availability(), Availability::studentId, "availability entry for student");
        unique(data.closures(), RoomClosures::roomId, "closures entry for room");
        unique(data.events(), Event::id, "event ID");
        for (Availability entry : data.availability()) {
            requireStudent(studentIds, entry.studentId(), "Availability");
        }
        for (RoomClosures entry : data.closures()) {
            if (!roomIds.contains(entry.roomId())) {
                throw new StorageException("Closures refer to unknown room " + entry.roomId() + ".");
            }
        }
        for (Event event : data.events()) {
            for (ReschedulingHistoryEntry previous : event.history()) {
                if (!roomIds.contains(previous.roomId())) {
                    throw new StorageException(
                            "Rescheduling history for event " + event.id()
                                    + " refers to unknown room "
                                    + previous.roomId() + ".");
                }
            }
            for (String invitee : event.details().inviteeIds()) {
                requireStudent(studentIds, invitee, "Event " + event.id());
            }
            if (event.roomId() != null && !roomIds.contains(event.roomId())) {
                throw new StorageException("Event " + event.id() + " refers to unknown room " + event.roomId() + ".");
            }
        }
    }

    /**
     * Collects keys, rejecting the first one that repeats.
     *
     * @param records records to check
     * @param key     extracts the key that must be unique
     * @param what    name of the key for the error message
     * @param <T>     record type
     * @return the set of keys
     * @throws StorageException if a key repeats
     */
    private static <T> Set<String> unique(List<T> records, Function<T, String> key, String what) {
        Set<String> seen = new HashSet<>();
        for (T record : records) {
            if (!seen.add(key.apply(record))) {
                throw new StorageException("duplicate " + what + " " + key.apply(record) + ".");
            }
        }
        return seen;
    }

    /**
     * Rejects a reference to a student that is not in the file.
     *
     * @param studentIds IDs of every stored student
     * @param id         the referenced ID
     * @param owner      what holds the reference, for the error message
     * @throws StorageException if the student does not exist
     */
    private static void requireStudent(Set<String> studentIds, String id, String owner) {
        if (!studentIds.contains(id)) {
            throw new StorageException(owner + " refers to unknown student " + id + ".");
        }
    }

    /**
     * Converts the file format into domain records, validating each one.
     *
     * @param json the parsed file
     * @return the domain contents
     * @throws ValidationException    if a record breaks a domain rule
     * @throws DateTimeParseException if a date or time is malformed
     */
    private static Contents fromJson(DataFileJson json) {
        List<Availability> availability = new ArrayList<>();
        for (AvailabilityJson entry : orEmpty(json.availability())) {
            availability.add(new Availability(entry.studentId(), intervals(entry.intervals())));
        }
        List<RoomClosures> closures = new ArrayList<>();
        for (ClosureJson entry : orEmpty(json.closures())) {
            closures.add(new RoomClosures(entry.roomId(), intervals(entry.intervals())));
        }
        List<Event> events = new ArrayList<>();
        for (EventJson e : orEmpty(json.events())) {
            EventDetails details = new EventDetails(e.title(), e.inviteeIds(),
                    LocalDate.parse(e.firstDay()), LocalDate.parse(e.lastDay()),
                    e.durationMinutes(), e.requiredFeatures(), e.minimumAttendance());
            AvailabilityInterval slot = e.slot() == null ? null : new AvailabilityInterval(
                    LocalDate.parse(e.slot().date()), LocalTime.parse(e.slot().start()), LocalTime.parse(e.slot().end()));
            List<ReschedulingHistoryEntry> history = new ArrayList<>();

            for (ReschedulingHistoryJson entry : orEmpty(e.history())) {
                if (entry == null || entry.slot() == null) {
                    throw new ValidationException(
                            "Rescheduling history requires a previous reservation.");
                }

                AvailabilityInterval previousSlot =
                        intervals(List.of(entry.slot())).get(0);

                history.add(new ReschedulingHistoryEntry(
                        entry.roomId(),
                        previousSlot,
                        entry.responses()));
            }

            events.add(new Event(e.id(), details, e.status(),
                    e.responses() == null ? Map.of() : e.responses(),
                    e.roomId(), slot, history));
        }
        return new Contents(orEmpty(json.rooms()), orEmpty(json.students()), availability, closures, events);
    }

    /**
     * Converts intervals from the file format, validating each one.
     *
     * @param json the parsed intervals, possibly null
     * @return the domain intervals
     * @throws ValidationException    if an interval breaks a domain rule
     * @throws DateTimeParseException if a date or time is malformed
     */
    private static List<AvailabilityInterval> intervals(List<IntervalJson> json) {
        return orEmpty(json).stream()
                .map(i -> new AvailabilityInterval(LocalDate.parse(i.date()), LocalTime.parse(i.start()), LocalTime.parse(i.end())))
                .toList();
    }

    /**
     * Converts intervals into the file format.
     *
     * @param intervals the domain intervals
     * @return the file representation
     */
    private static List<IntervalJson> toJson(List<AvailabilityInterval> intervals) {
        return intervals.stream()
                .map(i -> new IntervalJson(i.date().toString(), i.start().toString(), i.end().toString()))
                .toList();
    }

    /**
     * Converts domain records into the file format.
     *
     * @param data the contents to save
     * @return the file representation
     */
    private static DataFileJson toJson(Contents data) {
        List<AvailabilityJson> availability = data.availability().stream()
                .map(a -> new AvailabilityJson(a.studentId(), toJson(a.intervals())))
                .toList();
        List<ClosureJson> closures = data.closures().stream()
                .map(c -> new ClosureJson(c.roomId(), toJson(c.intervals())))
                .toList();
        List<EventJson> events = data.events().stream()
                .map(e -> new EventJson(e.id(), e.details().title(), e.details().inviteeIds(),
                        e.details().firstDay().toString(), e.details().lastDay().toString(),
                        e.details().durationMinutes(), e.details().requiredFeatures(),
                        e.details().minimumAttendance(), e.status(), e.responses(), e.roomId(),
                        e.slot() == null ? null : new IntervalJson(e.slot().date().toString(),
                                    e.slot().start().toString(), e.slot().end().toString()),
                                    e.history().stream()
                                            .map(h -> new ReschedulingHistoryJson(
                                                    h.roomId(),
                                                    new IntervalJson(
                                                            h.slot().date().toString(),
                                                            h.slot().start().toString(),
                                                            h.slot().end().toString()),
                                                    h.responses()))
                                            .toList()))
                .toList();
        return new DataFileJson(FORMAT_VERSION, data.rooms(), data.students(), availability, closures, events);
    }

    /**
     * Treats a missing JSON array as empty.
     *
     * @param list the parsed list, possibly null
     * @param <T>  element type
     * @return the list, or an empty list
     */
    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }

    /** Everything the store holds, as domain records. */
    private record Contents(List<Room> rooms, List<Student> students, List<Availability> availability,
                            List<RoomClosures> closures, List<Event> events) {
    }

    /**
     * Top-level shape of the data file. Rooms and students are written as their domain records.
     * Files before version 3 have no closures.
     */
    record DataFileJson(int formatVersion, List<Room> rooms, List<Student> students,
                        List<AvailabilityJson> availability, List<ClosureJson> closures, List<EventJson> events) {
    }

    /** One student's availability in the data file. */
    record AvailabilityJson(String studentId, List<IntervalJson> intervals) {
    }

    /** One room's closures in the data file. */
    record ClosureJson(String roomId, List<IntervalJson> intervals) {
    }

    /** One availability interval in the data file, with ISO date and HH:mm times. */
    record IntervalJson(String date, String start, String end) {
    }

    /**
     * A previous event reservation and its attendance responses
     * recorded before a replacement was confirmed (CR-02).
     */
    record ReschedulingHistoryJson(
            String roomId,
            IntervalJson slot,
            Map<String, AttendanceResponse> responses) {
    }

    /**
     * One event in the data file, with ISO dates. The room and time
     * are present only for a SCHEDULED event. Rescheduling history
     * records previous reservations and attendance responses.
     * Files before version 3 have no history.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record EventJson(String id, String title, List<String> inviteeIds, String firstDay, String lastDay,
                     int durationMinutes, Set<RoomFeature> requiredFeatures, int minimumAttendance,
                     EventStatus status, Map<String, AttendanceResponse> responses,
                     String roomId, IntervalJson slot,
                     List<ReschedulingHistoryJson> history) {
    }
}
