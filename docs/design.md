# CampusPlan Design (P3)

This document describes the delivered code: P1 (FR-01 to FR-03), P2 (FR-04 suggestions, FR-05 scheduling and cancelling, FR-06 attendance responses, FR-07 event filtering and roster export, and FR-08 undo and redo), and P3 (FR-09 room closures, the NEEDS_REPLAN flag and data file migration, and FR-10 replacement suggestions, preview, confirmation and rescheduling history). Every class in section 1 exists in `src/main/java`. Section 2 marks which release delivered each operation.

## 1. Architecture

CampusPlan has four layers, one package each under `com.campusplan`. Dependencies only point downward. `Main` is the only class that knows every layer; it builds the objects and connects them.

| Layer | Package | Responsibility | May depend on |
|---|---|---|---|
| Presentation | `ui` | Read operator input, print results and `Error:` lines, display replacement previews and rescheduling history | `application`, `domain` |
| Application | `application`, `application.scheduling` | Use-case operations and rules that span several records (unique emails, invitees exist, ID generation, sorting, scheduling suggestions, attendance validation, participant eligibility, availability protection, event filtering and roster export, room closures, the NEEDS_REPLAN flag, replacement suggestions, preview and confirmation) | `persistence` interfaces, `domain` |
| Domain | `domain` | Immutable records that validate themselves (field limits, interval and merge rules, draft rules, closure duplicate rules, rescheduling history and attendance response transitions) | nothing |
| Persistence | `persistence` | Repository interfaces, in-memory test implementations, and the versioned JSON file store, including room closures and rescheduling history | `domain` |

### 1.1 Class diagram

```mermaid
classDiagram
    direction TB

    namespace ui {
        class CampusPlanCli {
            +run()
        }
        class CorruptDataPrompt {
            +askToSetAside(error, file) boolean
        }
    }

    namespace application {
        class StudentService {
            +create(name, email) Student
            +edit(id, name, email) Student
            +get(id) Student
            +search(query) List~Student~
        }
        class RoomService {
            +list() List~Room~
            +filter(minCapacity, features) List~Room~
        }
        class AvailabilityService {
            +add(studentId, date, start, end) List~AvailabilityInterval~
            +remove(studentId, date, start, end) List~AvailabilityInterval~
            +get(studentId) List~AvailabilityInterval~
            +isAvailable(studentId, date, start, end) boolean
        }
        class EventService {
            +create(details) Event
            +edit(id, details) Event
            +get(id) Event
            +list() List~Event~
            +list(date, status) List~Event~
        }
        class RosterExportService {
            +exportRoster(eventId, destination)
        }
        class SeedLoader {
            «interface»
            +canLoad() boolean
            +datasets() List~String~
            +load(dataset)
        }
        class SchedulingService {
            +suggest(eventId) SuggestionResult
            +confirm(eventId, chosen) Event
            +cancel(eventId) Event
            +recordResponse(eventId, studentId, response) Event
            +eligibleCount(eventId) int
            +closuresAffecting(eventId) List~AvailabilityInterval~
            +needsReplan(eventId) boolean
            +flaggedEvents() List~Event~
            +suggestReplacements(eventId) SuggestionResult
            +previewReplacement(eventId, chosen) ReplacementPreview
            +confirmReplacement(preview) Event
        }
        class ClosureService {
            +add(roomId, date, start, end) AvailabilityInterval
            +remove(roomId, date, start, end) AvailabilityInterval
            +list() List~RoomClosures~
            +affectedEvents(roomId, closure) List~Event~
            +room(roomId) Room
        }
        class SuggestionResult {
            «record»
            top
            rejectedForRoom
            rejectedForAttendance
        }
        class Suggestion {
            «record»
            roomId
            slot
            eligible
            ineligibleReasons
            +eligibleCount() int
        }
        class ReplacementPreview {
            «record»
            original
            proposed
            losingEligibility
            responsesToReset
            +timeChanged() boolean
        }
    }

    namespace domain {
        class Student {
            «record»
            id
            name
            email
        }
        class Room {
            «record»
            id
            name
            capacity
            features
            +hasFeatures(required) boolean
        }
        class RoomFeature {
            «enumeration»
            WHITEBOARD
            PROJECTOR
            ACCESSIBLE
        }
        class AvailabilityInterval {
            «record»
            date
            start
            end
            +overlaps(other) boolean
            +overlapsOrTouches(other) boolean
            +covers(date, start, end) boolean
        }
        class Availability {
            «record»
            studentId
            intervals
            +with(interval) Availability
            +without(interval) Availability
            +isAvailable(date, start, end) boolean
        }
        class RoomClosures {
            «record»
            roomId
            intervals
            +with(closure) RoomClosures
            +without(closure) RoomClosures
            +overlapping(slot) List~AvailabilityInterval~
        }
        class EventDetails {
            «record»
            title
            inviteeIds
            firstDay
            lastDay
            durationMinutes
            requiredFeatures
            minimumAttendance
        }
        class Event {
            «record»
            id
            details
            status
            responses
            roomId
            slot
            history
            +draft(id, details)$ Event
            +withDetails(details) Event
            +schedule(roomId, slot) Event
            +cancel() Event
            +withResponse(studentId, response) Event
            +reschedule(roomId, slot) Event
        }
        class ReschedulingHistoryEntry {
            «record»
            roomId
            slot
            responses
        }
        class EventStatus {
            «enumeration»
            DRAFT
            SCHEDULED
            CANCELLED
        }
        class AttendanceResponse {
            «enumeration»
            PENDING
            ACCEPTED
            DECLINED
        }
        class ValidationException {
            operator-facing message
        }
    }

    namespace persistence {
        class StudentRepository {
            «interface»
            +findAll() List~Student~
            +findById(id) Optional~Student~
            +save(student)
            +delete(id)
        }
        class RoomRepository {
            «interface»
            +findAll() List~Room~
        }
        class AvailabilityRepository {
            «interface»
            +findAll() List~Availability~
            +findByStudentId(id) Optional~Availability~
            +save(availability)
            +delete(studentId)
        }
        class EventRepository {
            «interface»
            +findAll() List~Event~
            +findById(id) Optional~Event~
            +save(event)
            +delete(id)
        }
        class ClosureRepository {
            «interface»
            +findAll() List~RoomClosures~
            +findByRoomId(id) Optional~RoomClosures~
            +save(closures)
            +delete(roomId)
        }
        class InMemoryStudentRepository
        class InMemoryAvailabilityRepository
        class InMemoryEventRepository
        class InMemoryClosureRepository
        class JsonRoomRepository {
            +fromResource(path)$ JsonRoomRepository
        }
        class JsonDataStore {
            +open(file, catalogue)$ JsonDataStore
            +setAside(file)$ Path
            +isEmpty() boolean
            +loadSeed(json)
            +students() StudentRepository
            +rooms() RoomRepository
            +availability() AvailabilityRepository
            +events() EventRepository
            +closures() ClosureRepository
        }
        class StorageException {
            operator-facing message
        }
    }

    class Main {
        +main(args)$
    }

    CampusPlanCli --> StudentService
    CampusPlanCli --> RoomService
    CampusPlanCli --> AvailabilityService
    CampusPlanCli --> EventService
    CampusPlanCli --> RosterExportService
    CampusPlanCli --> SeedLoader
    CampusPlanCli --> SchedulingService
    CampusPlanCli --> ClosureService
    CampusPlanCli ..> ValidationException : catches
    CampusPlanCli ..> StorageException : catches

    StudentService --> StudentRepository
    RoomService --> RoomRepository
    AvailabilityService --> AvailabilityRepository
    AvailabilityService --> EventRepository : accepted commitments
    AvailabilityService --> StudentService : student exists
    EventService --> EventRepository
    EventService --> StudentService : invitees exist
    RosterExportService --> EventService : reads event
    RosterExportService --> StudentService : reads invitees
    SchedulingService --> EventRepository
    SchedulingService --> RoomRepository
    SchedulingService --> AvailabilityRepository
    SchedulingService --> ClosureRepository : closures
    ClosureService --> ClosureRepository
    ClosureService --> RoomRepository : room exists
    ClosureService --> EventRepository : affected events
    SchedulingService ..> SuggestionResult : returns
    SuggestionResult *-- Suggestion
    SchedulingService ..> ReplacementPreview : creates and confirms
    CampusPlanCli ..> ReplacementPreview : displays
    ReplacementPreview --> Event : original
    ReplacementPreview --> Suggestion : proposed
    ReplacementPreview --> AttendanceResponse : responses to reset

    Availability "1" *-- "*" AvailabilityInterval
    RoomClosures "1" *-- "*" AvailabilityInterval
    Event *-- EventDetails
    Event --> EventStatus
    Event --> AttendanceResponse
    Event --> AvailabilityInterval : slot, when SCHEDULED
    Event "1" *-- "0..*" ReschedulingHistoryEntry : history
    ReschedulingHistoryEntry --> AvailabilityInterval : previous slot
    ReschedulingHistoryEntry --> AttendanceResponse : previous responses
    EventDetails --> RoomFeature
    Room --> RoomFeature
    Student ..> ValidationException : throws
    Availability ..> ValidationException : throws
    RoomClosures ..> ValidationException : throws
    EventDetails ..> ValidationException : throws

    InMemoryStudentRepository ..|> StudentRepository
    InMemoryAvailabilityRepository ..|> AvailabilityRepository
    InMemoryEventRepository ..|> EventRepository
    InMemoryClosureRepository ..|> ClosureRepository
    JsonRoomRepository ..|> RoomRepository
    JsonDataStore ..> StudentRepository : provides
    JsonDataStore ..> RoomRepository : provides
    JsonDataStore ..> AvailabilityRepository : provides
    JsonDataStore ..> EventRepository : provides
    JsonDataStore ..> ClosureRepository : provides
    JsonDataStore ..> StorageException : throws

    Main ..> JsonDataStore : opens
    Main ..> CorruptDataPrompt : on StorageException
    Main ..> CampusPlanCli : starts
```

### 1.2 Error handling

The application uses two unchecked exception types for validation and storage errors. Roster export also handles file I/O and invalid destination path exceptions.

| Exception | Thrown by | Meaning | Handled by |
|---|---|---|---|
| `ValidationException` (domain) | Domain record constructors, `Availability.without`, `RoomClosures.with`, `RoomClosures.without`, `Event.withDetails`, `Event.schedule`, `Event.cancel`, `Event.withResponse`, `Event.reschedule`, services | Input breaks a rule, or an ID does not exist | `CampusPlanCli` prints `Error: <message>` and shows the menu again. Nothing was stored. |
| `StorageException` (persistence) | `JsonDataStore`, `JsonRoomRepository` | A file is missing, corrupt, or could not be written | At startup, `Main` exits for a bad catalogue, or asks `CorruptDataPrompt` about a bad data file. During a session, `CampusPlanCli` prints `Error: <message>`; the store has already undone the change in memory. |
| `IOException` (Java standard library) | `RosterExportService` | The destination file already exists or the CSV file could not be written | `CampusPlanCli` prints an export error and shows the menu again. Application records remain unchanged. |
| `InvalidPathException` (Java standard library) | `Path.of` | The supplied export destination is not a valid path | `CampusPlanCli` prints `Error: Invalid destination path.` and shows the menu again. |

A rejected operation never changes stored data, for three reasons:

- **Validation happens first.** Each operation builds and validates the new immutable record before calling `save`.
- **Failed writes are rolled back.** `JsonDataStore` puts back the previous value if the file write fails.
- **Replacement previews are read-only.** CR-02 generates and previews replacements without saving any changes. Confirmation revalidates the proposed reservation and checks that the original event and preview consequences have not changed. A discarded or rejected preview leaves the event, saved data and command history unchanged.

### 1.3 Ownership of mutable data

- **Domain objects never change.** Every domain object is an immutable Java record. Collections inside records (`inviteeIds`, `requiredFeatures`, `responses`, `intervals` and `history`, including those of `RoomClosures` and `ReschedulingHistoryEntry`) are copied into unmodifiable collections in the constructor, so a caller cannot change a stored record. Current attendance response changes cannot modify historical responses.
- **The store owns the maps.** `JsonDataStore` and the in-memory repositories own the only mutable maps. `findAll` returns an unmodifiable copy.
- **Services hold no application data.** Services keep references to repositories or other services rather than maintaining their own copies of application records, so they can be created per test. `RosterExportService` reads existing event and student records and builds the CSV locally for each export.
- **Replacement previews are immutable.** `ReplacementPreview` holds the original event, proposed suggestion, students losing eligibility and responses that would reset. It does not own or modify repository data.
- **Rescheduling history belongs to the event.** Each previous reservation and its attendance responses are stored in an immutable `ReschedulingHistoryEntry` within the event. Replacing the complete event record allows the reservation, current responses and history to be saved, undone and redone together.

### 1.4 Data file

All data is stored in one UTF-8 JSON file, by default `data/campusplan.json`. The following illustrative example shows the version 3 data structure:

```json
{
  "formatVersion": 3,
  "rooms": [ { "id": "R01", "name": "Maple Hall 101", "capacity": 6, "features": ["WHITEBOARD"] } ],
 "students": [
    { "id": "S001", "name": "Amira Castell", "email": "amira.castell@campusplan.example" },
    { "id": "S002", "name": "Jonah Whitfield", "email": "jonah.whitfield@campusplan.example" }
],
  "availability": [ { "studentId": "S001", "intervals": [ { "date": "2026-11-02", "start": "09:00", "end": "11:00" } ] } ],
  "closures": [ { "roomId": "R01", "intervals": [ { "date": "2026-11-02", "start": "14:00", "end": "16:00" } ] } ],
  "events": [ { "id": "E001", "title": "Capstone project meeting", "inviteeIds": ["S001", "S002"],
                "firstDay": "2026-11-02", "lastDay": "2026-11-04", "durationMinutes": 120,
                "requiredFeatures": ["WHITEBOARD"], "minimumAttendance": 2, "status": "SCHEDULED",
                "responses": { "S001": "PENDING", "S002": "PENDING" },
                "roomId": "R01", "slot": { "date": "2026-11-02", "start": "13:00", "end": "15:00" },
                "history": [
                {
                    "roomId": "R01",
                    "slot": {
                    "date": "2026-11-02",
                    "start": "09:00",
                    "end": "11:00"
                    },
                    "responses": {
                    "S001": "ACCEPTED",
                    "S002": "DECLINED"
                    }
                }
                ] } ]
}
```

`roomId` and `slot` are only written for a `SCHEDULED` event; drafts and cancelled events leave them out. Version 2 added these two fields. Version 3 (CR-01) added `closures`, one entry per room, and a rescheduling `history` list on every event. CR-02 populates this list with previous reservations and their attendance responses. Each history entry contains a room ID, an interval and a response map. Entries are stored in the order in which replacements occurred. NEEDS_REPLAN is never stored (ADR-006).

Version 1 and 2 files still load, with no closures and empty history. Opening a file writes nothing. Before the first save over a version 1 or 2 file, the original is copied to `campusplan.json.v1-backup` or `campusplan.json.v2-backup`; if that name is taken, a timestamp is added, so an earlier backup is never replaced. If the copy fails, nothing is saved. Every later save is a normal version 3 save.

CR-02 also validates rescheduling history when loading a data file. Every historical room must exist, every historical interval must satisfy the domain interval rules, and every historical response map must contain exactly the event's invitees with valid attendance responses. Invalid history is rejected through the existing corrupt-file handling mechanism without overwriting the original file.

Historical reservations are not active bookings and are not checked against current availability, room closures or other reservations. Current reservations, attendance responses and rescheduling history are saved together as one event record using the existing atomic save mechanism.

Rescheduling history survives application restart. The undo and redo command stacks remain session-based and are not persisted (ADR-007).

## 2. Interface contracts

These contracts let team members build and test components without waiting for the CLI. Each service can be tested over the in-memory repositories, as the P1 unit tests already do.

The common rules for every operation:

- **IDs:** arguments are trimmed before lookup.
- **Validation failures:** throw `ValidationException` and change nothing.
- **Storage failures:** throw `StorageException` and change nothing.
- **Export failures:** CSV file I/O failures throw `IOException`. Exporting does not change stored application records.
- **Return values:** every result is an immutable record or an unmodifiable list.

### 2.1 Event planning (delivered in P1, `EventService`)

| Operation | Input | Result | Validation failures (`ValidationException`) |
|---|---|---|---|
| `create(EventDetails)` | Planning fields, already validated by the `EventDetails` constructor | New `Event` with the next ID `E###`, status `DRAFT`, all invitees `PENDING` | An invitee ID is not an existing student. No ID is used up. |
| `edit(String id, EventDetails)` | Existing event ID and the complete new planning fields | Updated `Event` with the same ID and status. Kept invitees keep their response; added ones are `PENDING`. | Unknown ID; event is not `DRAFT`; unknown invitee |
| `get(String id)` | Event ID | The `Event` | Unknown ID |
| `list()` | – | All events, sorted by first day, then ID | – |
| `list(LocalDate date, EventStatus status)` (FR-07) | Optional date and status; null means no filter | Matching events, sorted by first day, then ID | None; text input is validated by the CLI |

`EventDetails` rejects:

- a title that isn't 1–100 characters;
- fewer than 2 or more than 20 invitees, or any repeated invitee;
- a date window that isn't 1–7 days, or that ends before it starts;
- a duration outside 30–180 minutes or not in 30-minute steps;
- a minimum attendance outside 2 to the invitee count.

`AvailabilityService` (also delivered) follows the same pattern: `add`, `remove` and `isAvailable` take a student ID, a date, a start time and an end time. `get` takes a student ID. `add` and `remove` return the student's merged intervals after the change. For FR-06, the service also uses `EventRepository` to check accepted scheduled events before saving an availability removal. If the removal would invalidate an accepted commitment, it throws `ValidationException` identifying the conflicting event IDs and leaves availability unchanged.

### 2.2 Scheduling and attendance responses (FR-04, FR-05 and FR-06 delivered)

`SchedulingService`, `Suggestion` and `SuggestionResult` are in `application.scheduling`. `suggest`, `confirm`, `cancel`, `recordResponse` and `eligibleCount` are implemented. The CR-01 operations (`closuresAffecting`, `needsReplan`, `flaggedEvents`) are in section 2.6. The CR-02 operations (`suggestReplacements`, `previewReplacement`, `confirmReplacement`) and the `ReplacementPreview` record are described in section 2.7.

```java
public record Suggestion(String roomId, AvailabilityInterval slot,
                         List<String> eligible, Map<String, String> ineligibleReasons) { }

public record SuggestionResult(List<Suggestion> top, int rejectedForRoom, int rejectedForAttendance) { }

public class SchedulingService {
    SuggestionResult suggest(String eventId);
    Event confirm(String eventId, Suggestion chosen);
    Event cancel(String eventId);
    Event recordResponse(String eventId, String studentId, AttendanceResponse response);
    int eligibleCount(String eventId);
}
```

| Operation | Input | Result | Validation failures |
|---|---|---|---|
| `suggest` (delivered) | ID of a `DRAFT` event | A candidate is one room and one start on a 30-minute boundary in the date window, ending by 22:00. Up to 5 valid candidates, ranked by eligible count (highest first), then date and time, then fewest unused seats (room capacity minus invitees), then room ID. Both rejection counts are always set; a candidate that fails a room rule counts only as a room rejection, so the counts never overlap. If none qualify, `top` is empty. | `No event with ID E404.`; `Only DRAFT events can get suggestions; event E001 is SCHEDULED.` The result is read-only and reserves nothing. |
| `confirm` (delivered) | Event ID and a suggestion previously returned (only its room and time are used) | Event with status `SCHEDULED` and its room and time, saved in one write. Saving it is what reserves the room, because the room-free rule counts every `SCHEDULED` event. Responses are not changed; nobody is accepted automatically. | Checked in this order, and nothing is saved if any fails: the event exists and is a `DRAFT` (`Event E001 is CANCELLED and cannot be scheduled again.`); the room exists; the time fits the event's window and duration; then every room rule and the minimum attendance are checked again against the current data (`That suggestion is no longer valid: room booked for E101 at 13:30-14:30.`, `... only 2 of 4 invitees can attend, fewer than the minimum of 3.`). |
| `cancel` (delivered) | ID of a `SCHEDULED` event | Event with status `CANCELLED`, responses and planning fields kept, room and time cleared, which releases the room and any accepted time | `Only SCHEDULED events can be cancelled; event E001 is DRAFT.` The CLI checks this and then asks the organizer to type `YES` before calling `cancel`. |
| `recordResponse` (delivered) | Event ID, student ID, attendance response | Updated scheduled event with the new response, saved after validation. PENDING and DECLINED release any accepted commitment. | Unknown event; event is not SCHEDULED; student is not an invitee; missing response; ACCEPTED when the event's room is closed at any minute of its time (CR-01, section 2.6), the student lacks full availability, or has accepted another overlapping scheduled event. |
| `eligibleCount` (delivered) | ID of a SCHEDULED event | Number of invitees who satisfy the availability and accepted-event conflict rules, independently of their response to this event. Read-only. | Unknown event; event is not SCHEDULED. |

**Data ownership:** `SchedulingService` is built from the `EventRepository`, `RoomRepository`, `AvailabilityRepository`, `ClosureRepository` and `CommandHistory`. Scheduling suggestions, replacement suggestions, replacement previews, eligibility calculations and NEEDS_REPLAN operations only read repository data through a read-only `Schedule` snapshot of events, availability and room closures. The service never writes closures. Successful confirmations, cancellations, attendance response changes and replacement confirmations save the complete event through the existing command and repository mechanism after every check has passed. `Suggestion`, `SuggestionResult` and `ReplacementPreview` are immutable records owned by the caller; the CLI looks up student and room names for display.

`Event` has nullable fields `roomId` and `slot` (an `AvailabilityInterval` holding the date, start and end), which are set only when the status is `SCHEDULED`. They were added for FR-04 so the rules could check scheduled events, and FR-05 saves them in data file format version 2 (section 1.4). `Event.schedule` and `Event.cancel` make the two status changes, so the rule that only a draft can be scheduled and only a scheduled event can be cancelled lives in one place.

`Event.withResponse` creates a new immutable event with the updated response while preserving its planning fields, status, room, time and rescheduling history. It validates the event status, invitee ID and response. `Event.reschedule` creates a replacement event with the same identity and planning fields, retaining the previous reservation and responses in its history (section 2.7).

For acceptance validation and eligibility calculation, `SchedulingService` reuses `AvailabilityRule` and `NoConflictRule` with a snapshot that excludes the event being evaluated. This prevents an existing accepted response from conflicting with itself. Eligibility is calculated from current availability and other accepted commitments, not from the number of accepted responses.

The CLI records responses through menu option 17 and displays eligibility and response totals through option 12. Eligibility is shown as N/A for draft and cancelled events. Recording a response can be undone and redone (FR-08, section 2.4); undo restores the invitee's previous response.

### 2.3 Storage (delivered in P1)

| Operation | Contract |
|---|---|
| `XRepository.findAll()` | Unmodifiable list in insertion order. Never null. |
| `XRepository.findById(id)` | `Optional.empty()` if the ID is unknown. Never throws for an unknown ID. |
| `XRepository.delete(id)` | Students, availability, events and room closures only (FR-08). Removes the record if it exists; an unknown ID writes nothing. With `JsonDataStore` a failed write throws `StorageException` and keeps the record in its place. Only used to undo a create, since the application never deletes records otherwise. |
| `XRepository.save(record)` | Inserts the record, or replaces the one with the same ID. Assumes the record is valid. With `JsonDataStore` it writes the file before returning. On a write failure it throws `StorageException`, restores the previous value, and leaves the old file intact. Saving an unchanged record writes nothing. |
| `JsonDataStore.open(file, catalogue)` | Missing file: an empty store with the catalogue rooms, and no file is written. Invalid file, or a format version other than 1 to 3: throws `StorageException` naming the file, the line and column, and the problem; the file is not changed. A version 1 or 2 file loads with no closures and empty history and is backed up before its first save (section 1.4). |
| `JsonDataStore.setAside(file)` | Renames the file to `<name>.corrupt-<timestamp>` with its contents unchanged and returns the new path. |
| `JsonDataStore.loadSeed(json)` | Only into an empty store (otherwise `ValidationException`). Corrupt seed data throws `StorageException` and leaves the store empty. |

**Parallel work:** a P2 developer can test against `InMemory*Repository` (unit tests) or `JsonDataStore` in a JUnit `@TempDir` (integration tests) without touching the CLI.

### 2.4 Undo and redo (delivered for P2, FR-08)

```java
public interface Command {
    void execute();    // performs the change; throws ValidationException or StorageException and changes nothing on failure
    void undo();       // restores exactly the state before execute()
    String describe(); // shown to the operator, e.g. "Add student S013"
}

public class CommandHistory {
    public void run(Command command); // execute; on success push onto undo stack and clear redo stack
    public String undo();             // undo the latest command, move it to the redo stack; returns its description
    public String redo();             // execute again, move it back to the undo stack
    public boolean canUndo();
    public boolean canRedo();
}
```

| Rule | Contract |
|---|---|
| Successful mutations | Every successful create, edit, availability change, confirmation, cancellation, attendance response, room closure change and replacement confirmation goes through `CommandHistory.run`. The services do this themselves, so the CLI cannot forget a route. |
| Attendance commitments (FR-06) | Undo and redo restore saved records directly and do not re-run the FR-06 checks. The data stays consistent because every change is in the history and undo is last-in-first-out: to undo an availability change that an acceptance relied on, the later acceptance must be undone first, and a new change after an undo clears redo, so an acceptance cannot be redone over availability that was removed after it was undone. |
| Replacement plans (CR-02) | A confirmed replacement is one `SaveRecordCommand` containing the complete original and replacement events. Undo restores the original reservation, attendance responses and rescheduling history together. Redo restores the complete replacement. |
| Replacement previews (CR-02) | Generating suggestions, previewing replacements, discarding previews and viewing rescheduling history are read-only operations. They do not enter the command history. Failed replacement confirmations also leave both command stacks unchanged. |
| Wiring | `Main` creates one `CommandHistory` and passes it to `StudentService`, `AvailabilityService`, `EventService`, `SchedulingService`, `ClosureService` and `CampusPlanCli`. Each P1 and P2 service also has a constructor without a history (it then makes its own), which the unit tests use. `ClosureService` always takes one. |
| Changes that change nothing | Editing a student or draft to the same values, adding availability that is already covered, or recording the response an invitee already has, saves nothing and is not recorded, so undo never "undoes" a no-op. |
| Failed operations and exports | A command that throws is not added to history. Exports, seed loading and read-only operations never enter history. |
| Capacity | No limit within a session, so at least 20 operations can always be undone. Commands only hold references to immutable records. |
| New mutation after undo | Clears the redo stack. |
| Nothing to undo or redo | `undo()` or `redo()` throws `ValidationException("Nothing to undo.")` (or "Nothing to redo."). |
| Saving | Each `execute` and `undo` saves through the repositories, so quitting after an undo keeps the restored state. The undo and redo command stacks are not saved and start empty after a restart. CR-02 rescheduling history is part of the event record and survives restart. |
| Failed undo or redo | If the save fails, `StorageException` is passed on, the store keeps its previous state, and the command stays on its stack so it can be tried again. |
| CLI | Option 19 prints `Undone: <description>`, option 20 prints `Redone: <description>`; an empty stack prints `Error: Nothing to undo.` or `Error: Nothing to redo.` |
| Ownership | A command keeps the immutable records from before and after the change. Because records never change, keeping references is safe. |

CR-02 does not require a new command implementation or a composite command. The reservation, attendance responses and rescheduling history all belong to the same immutable event record. Replacing that record through `SaveRecordCommand` is sufficient to save, undo and redo the complete replacement atomically.

When undo restores a reservation that overlaps an existing room closure, NEEDS_REPLAN is calculated again from the current closures. The flag is not part of the saved command or event record.

### 2.5 Event filtering and roster export (FR-07)

Event filtering extends the existing `EventService`. The CLI accepts
optional date and status filters through menu option 13. Blank inputs
are passed to the service as null values.

The date filter depends on the event status:

- DRAFT: the selected date must fall within the event's planning window.
- SCHEDULED: the selected date must match the actual scheduled date.
- CANCELLED: the selected date must fall within the original planning window.

Both ends of the planning window are inclusive. When both filters are
provided, an event must satisfy both. The existing ordering by first
day and then event ID is retained.

The existing event details operation (menu option 12) is reused.

`RosterExportService` is in the application package and is constructed
with `EventService` and `StudentService`.

| Operation | Input | Result | Failures |
|---|---|---|---|
| `exportRoster(String eventId, Path destination)` | Existing event ID and destination file path | Creates a UTF-8 CSV file containing every invitee and their current attendance response | Unknown event: `ValidationException`. Existing file or unwritable destination: `IOException`. |

The CSV header is `student_id,name,email,response`. Invitees are
exported in the order stored in the event. Fields containing commas,
quotation marks, carriage returns or line feeds are enclosed in double
quotes. Embedded double quotes are doubled. Records are separated by
CRLF line endings.

The service builds the CSV before writing it and uses `CREATE_NEW`
to prevent overwriting existing files. The destination directory must
already exist.

**Data ownership:** Filtering and exporting only read application
records. Neither operation calls a repository save method or changes
event responses. They must remain outside the undo and redo history
described in section 2.4.

**Tests:** `EventServiceTest`, `RosterExportServiceTest` and
`CampusPlanCliPlanningAcceptanceTest` cover filtering, date boundaries,
CSV contents, escaping, UTF-8 encoding, attendance responses and
invalid export destinations.

### 2.6 Room closures and NEEDS_REPLAN (CR-01, FR-09)

`ClosureService` is in the application package and is built from the `ClosureRepository`, the `RoomRepository`, the `EventRepository` and the shared `CommandHistory`. A room's closures are one `RoomClosures` record, holding its closures as `AvailabilityInterval`s, so they follow the same 30-minute and opening-hour rules as availability. Unlike availability, overlapping closures are not merged, so each one can be removed on its own.

| Operation | Input | Result | Validation failures |
|---|---|---|---|
| `ClosureService.add` | Room ID, date, start, end | The stored closure. Saved through the history (`Close R01 on 2026-11-02 14:00-16:00`). Overlapping closures of the same room are kept as separate entries. | `No room with ID R99.`; the interval rules; `R01 is already closed on 2026-11-02 14:00-16:00.` |
| `ClosureService.remove` | Room ID and the exact date and times the closure was added with | The removed closure. Saved through the history (`Reopen R01 on ...`). Other closures stay, even overlapping ones. | `No room with ID R99.`; the interval rules; `R01 has no closure on 2026-11-02 14:00-15:00.` |
| `ClosureService.list` | – | Each room's closures, by room ID, each sorted by date, start and end. Rooms with none are left out. | – |
| `ClosureService.affectedEvents` | Room ID and a closure | The SCHEDULED events in that room whose time overlaps the closure. Read-only. | – |
| `SchedulingService.closuresAffecting` | Event ID | The closures of the event's room that overlap its time, or an empty list if it is not SCHEDULED. Read-only. | Unknown event |
| `SchedulingService.needsReplan` | Event ID | True if `closuresAffecting` is not empty. | Unknown event |
| `SchedulingService.flaggedEvents` | – | Every SCHEDULED event that needs a replan, in stored order. | – |

How closures affect the rest of the application:

- **New bookings.** `RoomOpenRule` is a room rule (section 3.2), so `suggest` never offers a room at a time it is closed, those candidates count as rejected for the room, and `confirm` rejects a suggestion that became stale (`That suggestion is no longer valid: room closed 14:00-16:00.`).
- **Acceptance.** `recordResponse` rejects ACCEPTED when the event's own room and time overlap a closure (`Cannot accept event E001: R01 is closed 14:00-16:00 on 2026-11-02.`). PENDING and DECLINED are still saved.
- **Existing plans are kept.** A closure never changes an event. A flagged event keeps its status, room, time and responses, still occupies its room (`RoomFreeRule`), and its ACCEPTED invitees keep their commitments (`NoConflictRule`).
- **NEEDS_REPLAN is derived.** It is worked out from the current closures every time it is asked for and never saved, so it clears as soon as the last overlapping closure is removed or the event is cancelled, and it is correct after undo, redo and a restart (ADR-006). A closure that only touches the event's time does not flag it.
- **CLI.** Options 21, 22 and 23 add, remove and list closures. Adding names the events that now need a replan; removing names the events that no longer do. The event list (option 13) shows a flagged event as `SCHEDULED NEEDS_REPLAN`, and viewing it (option 12) adds a `Needs replan:` line naming the closures.

**Tests:** `RoomClosuresTest`, `RoomOpenRuleTest`, `ClosureServiceTest`, `SchedulingServiceClosureTest`, `JsonDataStoreTest`, `JsonDataStoreMigrationTest` and `CampusPlanCliClosureAcceptanceTest` cover AC-14 to AC-16 in `requirements-p3.md`.

### 2.7 Replacement plans and rescheduling history (CR-02, FR-10)

CR-02 extends `SchedulingService` to allow an organizer to replace the reservation of an existing SCHEDULED event without cancelling or recreating it. The event retains its ID, planning details, invitees and status.

Replacement suggestions reuse the existing scheduling rules and ranking algorithm. The event being rescheduled is excluded from the `Schedule` snapshot so that its own reservation and accepted attendance commitments do not prevent a replacement. All other reservations, accepted commitments, availability restrictions and room closures remain applicable.

| Operation | Input | Result | Validation failures |
|---|---|---|---|
| `suggestReplacements` | ID of a SCHEDULED event | Up to five ranked replacement suggestions using the original planning constraints. The current room and time combination is excluded. No reservation is changed. | Unknown event; event is not SCHEDULED. |
| `previewReplacement` | Event ID and selected suggestion | Immutable `ReplacementPreview` containing the original event, validated proposed suggestion, students losing eligibility and attendance responses that would reset. | Unknown event; incorrect status; missing suggestion; identical reservation; unknown room; invalid date, time or duration; failed room rules; insufficient eligible attendance. |
| `confirmReplacement` | Previously generated `ReplacementPreview` | Updated SCHEDULED event with the replacement reservation, appropriate attendance responses and appended rescheduling history. Saved as one reversible command. | Missing preview; changed original event; replacement no longer qualifies; changed preview consequences. |
| `Event.reschedule` | Replacement room ID and interval | New immutable event with the same ID, details and status, updated reservation and appended history. | Event is not SCHEDULED; invalid room or interval; identical reservation. |
| `Event.history` | None | Unmodifiable list of previous reservations and their attendance responses, in chronological replacement order. | None. |

#### 2.7.1 Replacement suggestion generation

The existing `suggest` operation and the new `suggestReplacements` operation share the private `generateSuggestions` method.

Replacement generation:

- Uses the original event's invitees, duration, required room features, minimum attendance and date window.
- Excludes only the event being rescheduled from the scheduling snapshot.
- Excludes the exact current room and time combination from the candidates.
- Applies the existing room and invitee rules.
- Retains the existing ranking criteria and rejection counts.
- Returns an empty suggestion list when no replacement qualifies.

The original reservation and attendance commitments remain active until a replacement is successfully confirmed or the event is cancelled.

#### 2.7.2 Replacement preview

`ReplacementPreview` is an immutable record in `application.scheduling`.

| Field | Type | Responsibility |
|---|---|---|
| `original` | `Event` | Immutable snapshot of the original event |
| `proposed` | `Suggestion` | Validated replacement room, interval and eligibility |
| `losingEligibility` | `List<String>` | IDs of students who would lose eligibility |
| `responsesToReset` | `Map<String, AttendanceResponse>` | Existing non-PENDING responses that would change |

The preview recalculates eligibility using current repository data rather than trusting the eligibility information in the selected suggestion.

The original event is retained as an immutable snapshot. Students losing eligibility are identified by comparing their eligibility at the original reservation with their eligibility at the proposed reservation.

The `timeChanged()` method compares the original and proposed intervals, including the date.

| Replacement type | Attendance response behaviour |
|---|---|
| Room-only change | All existing responses are preserved. |
| Date or time change | Every response becomes PENDING. |
| Discarded preview | All existing responses remain unchanged. |
| Failed confirmation | All existing responses remain unchanged. |

For a date or time change, `responsesToReset` identifies the non-PENDING responses that would change. The CLI also explains that every response will become PENDING.

#### 2.7.3 Confirmation and atomic replacement

Confirmation follows these steps:

1. Retrieve the current event and compare it with the original event stored in the preview.
2. Recalculate the preview using the current repository data.
3. Reject confirmation if the event or preview consequences have changed.
4. Construct the replacement event using `Event.reschedule`.
5. Save the complete replacement through `SaveRecordCommand.replace` and `CommandHistory.run`.
6. Return the successfully saved event to the CLI.

The original event is not cancelled. Its previous reservation and responses are appended to its rescheduling history while its current reservation is replaced.

A failed validation or storage operation leaves the original event, saved file and command history unchanged.

#### 2.7.4 Rescheduling history

`ReschedulingHistoryEntry` is an immutable record in the domain package.

| Field | Type | Responsibility |
|---|---|---|
| `roomId` | `String` | Previous room ID |
| `slot` | `AvailabilityInterval` | Previous reservation date, start time and end time |
| `responses` | `Map<String, AttendanceResponse>` | All attendance responses before the replacement |

Each successful replacement appends one history entry containing the previous room, date, start time, end time and all previous attendance responses.

History entries are not active reservations or attendance commitments. Subsequent attendance changes and event cancellation preserve the existing history.

The complete history is saved in the version 3 JSON file and survives restart. Undo and redo restore the complete event record, including its history, rather than independently adding or removing history entries.

#### 2.7.5 CLI integration

| Menu option | Behaviour |
|---|---|
| 24 - Reschedule event | Displays the current reservation, NEEDS_REPLAN flag when applicable, replacement suggestions and the selected replacement preview. Requires YES before confirmation. |
| 25 - View rescheduling history | Displays previous reservations and their attendance responses, followed by the current event status and reservation when applicable. Read-only. |
| 19 - Undo | Restores the complete previous event, including its reservation, responses and history. |
| 20 - Redo | Restores the complete replacement event. |

If no replacement qualifies, the CLI explains the result and leaves the event unchanged. The organizer can retain the existing event or cancel it through option 16.

The existing event view and event list continue to derive NEEDS_REPLAN from current closures. No real notifications are sent.

#### 2.7.6 Verification

| Test class | New tests | Coverage |
|---|---:|---|
| `EventReschedulingTest` | 11 | Immutable history, response transitions and domain validation |
| `ReplacementSuggestionTest` | 14 | Original constraints, reservation conflicts, accepted commitments and closures |
| `ReplacementPreviewTest` | 25 | Preview consequences, confirmation, revalidation, undo and redo |
| `ReschedulingPersistenceTest` | 9 | Restart persistence, migration, malformed history and failed saves |
| `CampusPlanCliReschedulingAcceptanceTest` | 16 | Complete organizer workflow, rejected input, history display and P2 migration |
| **Total** | **75** | |

All 554 tests passed on `feat/CR-02` on 2026-12-08, with zero failures, errors or skipped tests in the final successful run.

Manual acceptance testing also verified closure handling, replacement suggestions, preview cancellation, confirmation, attendance response resets, history display, undo, redo, restart persistence and preservation of the original P2 data file.

The detailed acceptance criteria and migration evidence are recorded in `requirements-p3.md`. Test mappings are recorded in `traceability.csv`.

Implementation: issue #15, commits `e64d25f`, `d7d561e`, `9ac2663`, `e9f5ab6` and `584eabc`.

## 3. Design patterns

### 3.1 Command: reversible operations (delivered for FR-08)

**Problem.** FR-08 needs undo and redo for every successful change, and related data must be restored together. Confirming a suggestion changes the event and reserves a room, and both must be restored together. Without a pattern, each CLI handler would need its own undo code, and history would be scattered across the UI.

```mermaid
classDiagram
    class Command {
        «interface»
        +execute()
        +undo()
        +describe() String
    }
    class CommandHistory {
        -undoStack Deque~Command~
        -redoStack Deque~Command~
        +run(Command)
        +undo() String
        +redo() String
    }
    class SaveRecordCommand~T~ {
        -before T
        -after T
        +create(description, T, save, delete)$ SaveRecordCommand
        +replace(description, T before, T after, save)$ SaveRecordCommand
        +execute()
        +undo()
    }
    class StudentService
    class AvailabilityService
    class EventService
    class SchedulingService
    class ClosureService
    CommandHistory o-- Command
    SaveRecordCommand ..|> Command
    StudentService --> CommandHistory : run
    AvailabilityService --> CommandHistory : run
    EventService --> CommandHistory : run
    SchedulingService --> CommandHistory : run
    ClosureService --> CommandHistory : run
    CampusPlanCli --> CommandHistory : undo / redo
```

| Item | Detail |
|---|---|
| Participants | `Command` (interface), `CommandHistory` (invoker), `SaveRecordCommand` (concrete command), the repositories (receivers), the five services (clients that create and run commands, including `ClosureService` from CR-01) and `CampusPlanCli` (asks for undo and redo). Files: `application/command/Command.java`, `CommandHistory.java`, `SaveRecordCommand.java`. |
| Collaboration | A service checks the rules and builds the new immutable record, then wraps it with the record it replaces (or none, for a create) in a `SaveRecordCommand` and passes it to `CommandHistory.run`, which saves it. `undo()` saves the `before` record again, or deletes a created record; `redo()` saves the `after` record again. |
| Benefits | One undo and redo mechanism for every operation. CR-01 closures needed no new command class: a room's closures are one record, so adding or removing a closure is one `SaveRecordCommand`. A room reservation is part of the event record, so scheduling and cancelling are undone with one command. Undo is easy to test without the CLI. Immutable records make `before` and `after` snapshots cheap and safe. Routing through the services means the CLI only needs the two menu options. |
| Costs | One more class per kind of change. Every mutation has to be routed through the history, so a forgotten route breaks undo silently. Tests must cover every route. |
| Simpler alternative | Snapshot the whole store before each change and restore it on undo (Memento). It's simpler, but it copies all data for every change and can't describe what is being undone. We may still use it inside `CompositeCommand` if per-record undo becomes complex. |
| Not needed | The planned `CompositeCommand` was not required for CR-02. The current reservation, attendance responses and rescheduling history belong to the same immutable event record. A single `SaveRecordCommand` can therefore replace and restore the complete event without coordinating multiple repository writes. |
| Tests | `CommandHistoryTest`: undo and redo order, new mutation clears redo, 25 operations undone and redone, failed command not recorded, nothing to undo or redo, failed undo or redo can be retried. `UndoRedoIntegrationTest`: every student, availability and event change undone and redone over a real data file, 20 mixed operations back to empty and forward again, the restored state reloaded after a restart, a failed undo save. `ScheduleUndoTest`: undoing a confirmation restores DRAFT and frees the room, redo, a new booking clearing redo, undoing a cancellation. `CampusPlanCliUndoAcceptanceTest`: the same scenarios through options 19 and 20, including exports and rejected input staying out of the history. `ClosureServiceTest` and `CampusPlanCliClosureAcceptanceTest`: undoing and redoing adding and removing a closure, and the NEEDS_REPLAN flag following. |

**CR-02 extension (P3):** Replacement confirmation reuses the existing Command pattern without introducing a new command class. `SchedulingService.confirmReplacement` validates the preview, constructs the replacement event and passes the original and replacement records to `SaveRecordCommand.replace`.

The command restores the complete event during undo and redo, including the reservation, attendance responses and rescheduling history. This also preserves compatibility with the derived NEEDS_REPLAN flag introduced in CR-01.

Replacement suggestions, previews, discarded previews and history viewing remain outside the command history. Failed confirmations do not create undo entries or clear the redo stack.

**Additional tests:** `ReplacementPreviewTest`, `ReschedulingPersistenceTest` and `CampusPlanCliReschedulingAcceptanceTest` verify complete replacement undo and redo, restoration of flagged events, preservation of earlier history, failed saves and read-only operations.

### 3.2 Strategy: scheduling and attendance rules (delivered for FR-04, reused for FR-06, extended for CR-01 and CR-02)

**Problem.** FR-04 needs every rejected candidate, and every ineligible invitee, to be explained ("room holds 5, event invites 6", "not available 13:00-15:00", "already accepted E002"). Room failures must be counted before attendance failures. CR-01 in P3 added room closures as a new reason ("room closed 14:00-16:00"). Writing all the checks in one long method would mix the rules with the ranking and make each new rule an edit to that method.

```mermaid
classDiagram
    class RoomRule {
        «interface»
        +check(Event, Room, AvailabilityInterval slot, Schedule) Optional~String~
    }
    class InviteeRule {
        «interface»
        +check(String studentId, AvailabilityInterval slot, Schedule) Optional~String~
    }
    class Schedule {
        «record»
        events
        availability
        closures
        +availabilityOf(studentId) Availability
        +scheduledOverlapping(slot) List~Event~
        +closuresOverlapping(roomId, slot) List~AvailabilityInterval~
    }
    class CapacityRule
    class FeatureRule
    class RoomOpenRule
    class RoomFreeRule
    class AvailabilityRule
    class NoConflictRule
    class SchedulingService {
        -ROOM_RULES$ List~RoomRule~
        -INVITEE_RULES$ List~InviteeRule~
        +suggest(eventId) SuggestionResult
        +recordResponse(eventId, studentId, response) Event
        +eligibleCount(eventId) int
        +suggestReplacements(eventId) SuggestionResult
        +previewReplacement(eventId, chosen) ReplacementPreview
        +confirmReplacement(preview) Event
    }
    RoomRule ..> Schedule : reads
    InviteeRule ..> Schedule : reads
    CapacityRule ..|> RoomRule
    FeatureRule ..|> RoomRule
    RoomOpenRule ..|> RoomRule
    RoomFreeRule ..|> RoomRule
    AvailabilityRule ..|> InviteeRule
    NoConflictRule ..|> InviteeRule
    SchedulingService o-- RoomRule
    SchedulingService o-- InviteeRule
```

| Item | Detail |
|---|---|
| Participants | `RoomRule` and `InviteeRule` (strategy interfaces); concrete rules `CapacityRule`, `FeatureRule`, `RoomOpenRule` (CR-01), `RoomFreeRule`, `AvailabilityRule`, `NoConflictRule`; `Schedule` (read-only snapshot of existing events, availability and room closures that the rules check against); `SchedulingService` (context). Files: `application/scheduling/*.java`. |
| Collaboration | For each candidate, `SchedulingService` applies the room rules in the order capacity, features, room open, room free. The first failure rejects the candidate for its room. If the room passes, it applies every invitee rule to each invitee to build the eligible list and the ineligible reasons (an invitee who fails both rules gets both reasons, joined by `; `), then ranks the valid candidates. FR-06 reuses the invitee rules to validate accepted responses and calculate current eligibility, excluding the event being evaluated from the snapshot. |
| Benefits | Each rule is small and unit-tested on its own, including boundary cases. The reasons shown to the organizer come straight from the rules. CR-01 added `RoomOpenRule` to the room rule list without changing the ranking code, so suggestions, confirmations and the rejection counts respect closures with no other change. The order of the list fixes the "room failures first" counting rule. Reusing the invitee rules also keeps attendance validation consistent with scheduling suggestions without duplicating the availability and conflict logic. |
| Costs | Six small classes instead of one method, and an extra layer to follow when reading `suggest`. Rules must not depend on each other. |
| Simpler alternative | One `suggest` method with an if-chain per rule. It's fine for a fixed rule set, but every new rule (closures in P3) edits the most complex method, and the reasons have to be built by hand in several places. |
| Tests | One test class per rule with boundary values: `CapacityRuleTest` (capacity equal to invitees, one short), `FeatureRuleTest`, `RoomFreeRuleTest` (adjacent 12:00-13:00 and 14:00-15:00 allowed, four kinds of overlap rejected), `AvailabilityRuleTest`, `NoConflictRuleTest` (adjacent accepted event allowed; PENDING and DECLINED ignored). `SchedulingServiceTest` covers the brief's acceptance table: five of six eligible, minimum six, room too small, adjacent reservations, accepted elsewhere, the tie-break order and 10 repeated searches, plus opening-hour boundaries and the no-result counts. `CampusPlanCliSuggestionAcceptanceTest` checks the explanation printed by the CLI. FR-06 extends `SchedulingServiceTest` with response validation, overlapping commitments, adjacent events, commitment release and eligibility calculation tests. CR-01 adds `RoomOpenRuleTest` (overlapping times rejected, touching times, other rooms and dates allowed, overlapping closures all named) and `SchedulingServiceClosureTest` (closed candidates counted as room rejections, stale suggestions, blocked acceptance, the NEEDS_REPLAN flag). |

**CR-02 extension (P3):** Replacement suggestions reuse all six existing scheduling strategies: `CapacityRule`, `FeatureRule`, `RoomOpenRule`, `RoomFreeRule`, `AvailabilityRule` and `NoConflictRule`.

The original scheduling and replacement operations share the private `generateSuggestions` method. Replacement evaluation uses a snapshot that excludes only the event being rescheduled, preventing its own reservation and accepted commitments from conflicting with proposed replacements.

The same strategies are applied during replacement preview and confirmation. This ensures that room restrictions, closures, availability and accepted commitments are evaluated consistently throughout the workflow.

**Benefits:**

- No duplicated scheduling or attendance validation rules.
- Consistent eligibility calculations and rejection explanations.
- Existing ranking behaviour is preserved.
- CR-01 room closures automatically apply to replacement suggestions.
- Existing rule implementations remain unchanged.

**Trade-offs:** `SchedulingService` has additional responsibilities for replacement previews and confirmation. The snapshot exclusion must be carefully controlled so that other events and closures continue to restrict replacement candidates.

**Additional tests:** `ReplacementSuggestionTest` verifies original planning constraints, exclusion of the current reservation, other reservations, accepted commitments and room closures. `ReplacementPreviewTest` verifies eligibility recalculation and rejection of replacements that become invalid before confirmation.

### 3.3 Patterns already in the P1 code

- **Repository.** The `StudentRepository`, `RoomRepository`, `AvailabilityRepository`, `EventRepository` and `ClosureRepository` interfaces hide storage from the services, with in-memory and JSON implementations. The brief requires this, so it is not counted as one of the two patterns above.
- **Immutable value objects.** All domain records are immutable. This makes Command snapshots safe and allows CR-02 to retain previous reservations and attendance responses without subsequent changes affecting historical records. The immutable `ReplacementPreview` also allows confirmation to detect changes to the original event and proposed replacement consequences.

## 4. Architecture decision records

### ADR-001: Keep business rules out of the user interface

| | |
|---|---|
| **Status** | Accepted (P1) |
| **Context** | The brief requires that core rules be testable without the UI (NFR-04) and that input handlers delegate business operations. The team may move from the CLI to a graphical interface later. Several members implement features in parallel, and the CLI is the last thing integrated. |
| **Alternatives** | 1. Validate and store directly in the CLI handlers. It's the fastest to write, but rules can only be tested by scripting the CLI, and a GUI would duplicate them. 2. Use a UI framework with built-in binding and validation (JavaFX properties). This ties the rules to the framework. 3. Four layers, with rules in self-validating domain records and services (chosen). |
| **Decision** | Use four packages: `ui`, `application`, `domain` and `persistence`. Field rules live in the domain record constructors, so an invalid record cannot exist. Rules that span records live in the services. The CLI only parses text (dates, numbers, comma lists), calls a service and prints the result or the `Error:` message. |
| **Consequences** | Every rule is covered by unit tests that never start the CLI. A GUI could reuse every service unchanged. Parsing text (for example "9am") is still the CLI's job, so the acceptance tests cover those messages. There are more classes than in a CLI-only design. |
| **Validation evidence** | `StudentServiceTest`, `AvailabilityServiceTest` and `EventServiceTest` run without the UI. The domain package has no `java.io` or `java.nio` imports. At the P2 release, domain coverage is 98.4% and application coverage 99.2% of lines, including the scheduling and command packages (`docs/test-report/coverage/`). `SchedulingServiceTest` and the rule tests also run without the UI. The CLI acceptance tests drive the same services through text input. |

### ADR-002: One versioned JSON file, atomic saves, fail closed on bad data

| | |
|---|---|
| **Status** | Accepted (P1) |
| **Context** | FR-03 and NFR-05 require that data survive restarts and that a failed save never silently discards the previous valid file. A corrupt file must produce a clear error and must not be overwritten. P3 (CR-01) must load P2 files, so the format needs a version. Seed data loads only into an empty application. |
| **Alternatives** | 1. One file per collection. Each write is smaller, but a crash between files can leave students and events out of step. 2. An embedded database (H2 or SQLite). It's transactional, but it adds a dependency, the brief asks for JSON, and it's harder to inspect. 3. Save only when quitting. It's simple, but a crash loses the whole session. 4. One JSON file holding everything, rewritten after each change through a temporary file and an atomic move (chosen). |
| **Decision** | `JsonDataStore` holds all data and provides the repository interfaces. Every `save` writes `campusplan.json.tmp` and then moves it over `campusplan.json`. If the write fails, the in-memory change is undone and `StorageException` is thrown. Loading validates every record and cross-reference and rejects unknown format versions without changing the file. The operator may then set the file aside (renamed, never deleted) after typing YES. |
| **Consequences** | A crash leaves either the old or the new file, never a half-written one. Every change rewrites the whole file, which is acceptable for the brief's sizes (about 100 events). Validating on load means a hand-edited file with one bad record is refused, not partly loaded. `formatVersion` lets P3 migrate P2 files, which CR-01 does (ADR-006). |
| **Validation evidence** | `JsonDataStoreTest`: round trip with the same IDs, UTF-8 names, corrupt, empty, cut-off and newer-version files rejected byte-for-byte unchanged, failed save keeps the previous file, interrupted save ignored, unchanged save not written, set-aside keeps identical contents. `CampusPlanCliPlanningAcceptanceTest#demoSliceSurvivesRestart`. |

### ADR-003: Command pattern for undo and redo

| | |
|---|---|
| **Status** | Accepted (P2, FR-08) |
| **Context** | FR-08 needs undo and redo of at least 20 successful operations in a session, restoring related data and reservations together. A new mutation after an undo clears redo. Failed operations and exports are not recorded. Saving after an undo must keep the restored state. The domain records are already immutable. |
| **Alternatives** | 1. Memento: copy the whole store before each change. It's simple and always correct, but it costs memory and time for every change and has no description to show ("Undo: add student S013"). 2. Inverse operations written by hand per feature (for example delete for add). This needs a reverse for every operation, and some changes have none, because physical deletion is out of scope. 3. Command objects that keep the immutable before and after records, with a composite for multi-record changes (chosen). |
| **Decision** | Use a `Command` interface (`execute`, `undo`, `describe`) and a `CommandHistory` with undo and redo stacks, as specified in section 2.4. Undo saves the previous records through the same repositories, so the file is updated. The implemented `SaveRecordCommand` retains immutable before and after records. A composite command was originally considered for multi-record operations but was deferred because reservations belong to the event record. CR-02 also retains rescheduling history within the event, allowing complete replacements to use the existing command implementation (ADR-007). |
| **Consequences** | Each mutation needs a command, which is more classes. Because records are immutable, a command only keeps references, so 20+ operations cost almost no memory. Undo goes through the normal save path, so a failed save during undo is reported like any other storage error. |
| **Validation evidence** | `CommandHistoryTest` (undo after create, redo after undo, mutation clears redo, 25 operations, failed command not recorded), `UndoRedoIntegrationTest#undoesAndRedoesTwentyMixedOperations` and `#savingAfterUndoPersistsRestoredState`, `ScheduleUndoTest#undoConfirmationRestoresDraftAndFreesRoom` and `#undoAndRedoResponse`, and `CampusPlanCliUndoAcceptanceTest` (including `#undoResponseThroughMenu`, which checks FR-06's availability protection after an undo). All 395 tests passed on `feat/FR-08` after merging FR-06 from `main` on 2026-11-29; the `application.command` package has 100% line and branch coverage. The composite command was deferred, since no current action changes more than one record (section 3.1). |

### ADR-004: Keep event filtering and roster export in the application layer

| | |
|---|---|
| **Status** | Accepted (P2, FR-07) |
| **Context** | FR-07 requires event filtering by date and status, event details and UTF-8 CSV roster export. The existing CLI and application services already support event and student lookup. The new operations must remain testable without the CLI and must not change application records. |
| **Alternatives** | 1. Implement filtering and CSV generation directly in the CLI. This requires fewer classes but mixes presentation with application logic. 2. Add both operations to `EventService`. This keeps the logic outside the CLI but introduces CSV formatting and file I/O responsibilities into the existing event service. 3. Extend `EventService` for filtering and introduce a separate `RosterExportService` for CSV export (chosen). |
| **Decision** | Add an overloaded `EventService.list(date, status)` method and a separate `RosterExportService` that uses the existing event and student services. Scheduled events are filtered by their actual scheduled date, while drafts and cancelled events use their inclusive planning window. Export uses UTF-8 encoding and creates a new file without overwriting existing files. |
| **Consequences** | The CLI remains responsible for input parsing and displaying results or errors. Filtering and export can be tested independently of the UI. The separate export service adds one class but avoids mixing CSV formatting with event management. Export does not change stored application data and must be excluded from undo and redo history. A failed write after file creation may leave an incomplete CSV file, but does not modify application records. |
| **Validation evidence** | Eight new filtering unit tests in `EventServiceTest`, ten unit tests in `RosterExportServiceTest`, and eleven new CLI acceptance tests in `CampusPlanCliPlanningAcceptanceTest`. All 311 tests passed on the FR-07 feature branch on 2026-11-27. Manual verification covered event filtering, event details, CSV export, opening the CSV in Excel and rejection of an existing destination file. Implementation: issue #8, commits `b031e6e` and `80bbbfe`. |

### ADR-005: Reuse scheduling rules for attendance validation

| | |
|---|---|
| **Status** | Accepted (P2, FR-06) |
| **Context** | FR-06 requires attendance responses, prevention of overlapping accepted commitments, protection of accepted availability and separate eligibility and response counts. FR-04 already provides availability and accepted-event conflict rules through the Strategy pattern. |
| **Alternatives** | 1. Implement attendance validation separately in `EventService`. This keeps event operations together but duplicates scheduling rules. 2. Introduce a separate attendance service. This separates responsibilities but requires additional coordination with the existing scheduling service. 3. Extend `SchedulingService` and reuse its existing invitee rules (chosen). |
| **Decision** | Add `recordResponse` and `eligibleCount` to `SchedulingService`, reusing `AvailabilityRule` and `NoConflictRule` with the current event excluded from the snapshot. Add `Event.withResponse` to create immutable updated events. Extend `AvailabilityService` with an `EventRepository` dependency to validate proposed availability removals against accepted scheduled events before saving. |
| **Consequences** | Scheduling suggestions and attendance validation use consistent eligibility rules. No new persistence format or repository interface is required. Availability removal now depends on event records, and `SchedulingService` has additional responsibilities. Failed validation leaves stored records unchanged. Eligibility is calculated when requested rather than stored separately. |
| **Validation evidence** | 42 new tests across `EventTest`, `SchedulingServiceTest`, `AvailabilityServiceTest` and `CampusPlanCliSchedulingAcceptanceTest`. All 353 tests passed on the FR-06 feature branch on 2026-11-29. Manual verification covered response changes, eligibility recalculation, commitment release, availability removal, persistence after restart and CSV export compatibility. Implementation: issue #10, commit `a7632c1`. |

### ADR-006: Store closures per room and derive NEEDS_REPLAN

| | |
|---|---|
| **Status** | Accepted (P3, CR-01) |
| **Context** | CR-01 needs closures that block new bookings and acceptances, a NEEDS_REPLAN flag that clears as soon as the last overlapping closure is removed, undo for closure changes (FR-08), and loading of P2 files with a backup. Booked events must keep their room, status and responses. |
| **Alternatives** | 1. Store NEEDS_REPLAN on the event when a closure is added. This is simple to display, but every closure add, remove, undo and redo must find and update the right events, and a missed case leaves a wrong flag saved in the file. 2. Add a NEEDS_REPLAN event status. The brief requires the status to stay SCHEDULED, and every status check in FR-05 to FR-08 would change. 3. Store each closure as its own record with an ID. This allows removal by ID, but adds an ID sequence, and a room's closures would be spread over many records. 4. Store one closure record per room, and work out the flag from the current closures whenever it is shown (chosen). |
| **Decision** | `RoomClosures(roomId, intervals)` is saved per room through a `ClosureRepository`, like availability per student, but overlapping intervals are not merged, so each closure can be removed on its own. A closure is identified by its room and exact interval, so a duplicate is simply the same values twice. NEEDS_REPLAN is calculated by `SchedulingService` from the SCHEDULED events and the current closures, and is never saved. Closures are applied by a new `RoomOpenRule` in the existing room rule list (Strategy), and by one check in `recordResponse`. The data file moves to version 3, with closures and an empty per-event history, and an older file is backed up before its first version 3 save. |
| **Consequences** | The flag can never be out of date, including after undo, redo and restart, because nothing about it is stored. Adding or removing a closure changes one record, so the existing `SaveRecordCommand` undoes it. Suggestions and confirmations respect closures without changes to the ranking code. Showing the flag means checking each scheduled event against its room's closures, which is quick at the brief's sizes (100 events). Removing a closure needs the exact values it was added with, which option 23 shows. Removing a room's last closure leaves an empty record for that room, as removing all of a student's availability does; an empty record does not count as data, so the sample data is still offered to an otherwise empty application. |
| **Validation evidence** | 73 new tests: `RoomClosuresTest` (11), `RoomOpenRuleTest` (9), `SchedulingServiceClosureTest` (16), `ClosureServiceTest` (10), `JsonDataStoreTest` (4 new, including a failed closure save), `JsonDataStoreMigrationTest` (10, on a copy of the retained `sample-data/campusplan-p2.json`) and `CampusPlanCliClosureAcceptanceTest` (13). All 479 tests passed on `feat/CR-01` on 2026-12-07, with 98.6% line coverage in `domain` and 99.3% across the application packages. Turning off the backup, `RoomOpenRule`, the acceptance check or the empty-record rule makes the matching tests fail. A run of the application on a copy of the P2 file showed the closure, the flag in the event list and view, the version 3 save and the `.v2-backup` file. |

### ADR-007: Immutable event history and atomic replacement confirmation

| | |
|---|---|
| **Status** | Accepted (P3, CR-02, FR-10) |
| **Context** | CR-02 requires organizers to replace scheduled reservations without losing the original event identity, planning constraints or attendance history. Replacement suggestions must respect existing scheduling rules, previews must not modify stored data, and confirmation must revalidate the proposed replacement. Undo and redo must restore the reservation, attendance responses and history together. |
| **Alternatives** | 1. Cancel the original event and create a replacement event. This would lose continuity of the event identity and complicate attendance tracking. 2. Store previous reservations in a separate history repository. This would require coordination between multiple records and introduce additional atomicity and undo requirements. 3. Modify the existing event during preview and reverse the changes if confirmation is declined. This introduces unnecessary writes and rollback risks. 4. Store immutable history within the event and confirm the complete replacement through the existing command mechanism (chosen). |
| **Decision** | Extend `Event` with an immutable list of `ReschedulingHistoryEntry` records. Reuse the existing scheduling strategies and ranking algorithm with a snapshot that excludes only the event being rescheduled. Introduce an immutable `ReplacementPreview` containing the original event and proposed replacement consequences. Confirmation recalculates the preview and rejects changes to the original event or replacement consequences. `Event.reschedule` creates the complete replacement record, which is saved through `SaveRecordCommand.replace` and `CommandHistory.run`. Retain JSON format version 3 and populate the existing per-event history field. |
| **Consequences** | The event retains its identity, planning details and SCHEDULED status. Room-only replacements preserve attendance responses, while date or time changes reset every response to PENDING. Historical reservations and responses remain read-only. A single repository write saves the complete replacement, so no composite command or additional repository is required. Strict preview revalidation may require the organizer to generate a new preview even when a changed replacement would still qualify. Event records grow as replacements accumulate. Rescheduling history survives restart, but undo and redo command stacks remain session-based. |
| **Validation evidence** | 75 new tests: `EventReschedulingTest` (11), `ReplacementSuggestionTest` (14), `ReplacementPreviewTest` (25), `ReschedulingPersistenceTest` (9) and `CampusPlanCliReschedulingAcceptanceTest` (16). All 554 tests passed on `feat/CR-02` on 2026-12-08 with zero failures, errors or skipped tests in the final successful run. Manual acceptance testing verified replacement suggestions, preview cancellation, confirmation, response resets, historical responses, undo, redo, restart persistence and P2 migration with a byte-identical backup. Implementation: issue #15, commits `e64d25f`, `d7d561e`, `9ac2663`, `e9f5ab6` and `584eabc`. |