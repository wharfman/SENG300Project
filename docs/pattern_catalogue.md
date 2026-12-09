# CampusPlan Pattern Catalogue (P3)

CampusPlan uses two design patterns that solve real problems in the P2 and P3 features: **Strategy** for the scheduling and attendance rules (FR-04, FR-06, FR-09 and FR-10) and **Command** for undo and redo (FR-08, FR-09 and FR-10). Both patterns were extended in P3 to support room closures and replacement plans without duplicating existing logic or introducing unnecessary command classes.

Each entry below gives the problem, where the pattern is in the code, how the parts work together, why we chose it over a simpler option, what it costs, and the tests that show it works. Section 3 lists the supporting patterns that the brief requires anyway, which we do not count as our two.

The full design is in `design.md` (section 3 for the patterns, ADR-003 and ADR-005 for the original decisions, ADR-006 for room closures and ADR-007 for replacement plans).

## 1. Strategy: scheduling and attendance rules

### 1.1 Problem

FR-04 has to try every room and every 30-minute start in the event's window, reject candidates that break a rule, and explain each rejection in words, for example "room holds 5, event invites 6" or "S006 Mateo Silvan: not available 13:00-15:00". The brief also says room failures are counted before attendance failures in the no-result message. FR-06 then needs the same availability and conflict checks to decide whether an invitee may ACCEPT. In P3, CR-01 added room closures as another reason a room can't be used.

If all of these checks were written inline in `suggest`, the ranking loop, the counting rule and the explanation text would all be mixed together. FR-06 would have to copy the checks, and every new rule would mean editing the most complicated method in the project.

CR-02 (FR-10) requires replacement suggestions for existing scheduled events. The same scheduling rules must apply while excluding only the event being rescheduled from reservation and attendance conflicts. Preview and confirmation must also use the same rules so that a replacement cannot be confirmed after becoming invalid.

### 1.2 Structure

```mermaid
classDiagram
    class SchedulingService {
        -ROOM_RULES$ List~RoomRule~
        -INVITEE_RULES$ List~InviteeRule~
        +suggest(eventId) SuggestionResult
        +confirm(eventId, Suggestion) Event
        +recordResponse(eventId, studentId, response) Event
        +eligibleCount(eventId) int
        +suggestReplacements(eventId) SuggestionResult
        +previewReplacement(eventId, chosen) ReplacementPreview
        +confirmReplacement(preview) Event
    }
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
        +events List~Event~
        +availability Map~String, Availability~
        +closures Map~String, RoomClosures~
        +availabilityOf(studentId) Availability
        +scheduledOverlapping(slot) List~Event~
        +closuresOverlapping(roomId, slot) List~AvailabilityInterval~
    }
    class Suggestion {
        «record»
        +roomId String
        +slot AvailabilityInterval
        +eligible List~String~
        +ineligibleReasons Map~String, String~
    }
    class SuggestionResult {
        «record»
        +top List~Suggestion~
        +rejectedForRoom int
        +rejectedForAttendance int
    }
    SchedulingService o-- RoomRule : 4, first failure rejects
    SchedulingService o-- InviteeRule : 2, all must pass
    CapacityRule ..|> RoomRule
    FeatureRule ..|> RoomRule
    RoomOpenRule ..|> RoomRule
    RoomFreeRule ..|> RoomRule
    AvailabilityRule ..|> InviteeRule
    NoConflictRule ..|> InviteeRule
    SchedulingService ..> Schedule : takes a snapshot
    RoomRule ..> Schedule : reads
    InviteeRule ..> Schedule : reads
    SchedulingService ..> SuggestionResult : returns
    SuggestionResult o-- "0..5" Suggestion
```

| Role | Class (package `com.campusplan.application.scheduling`) |
|---|---|
| Strategy interfaces | `RoomRule`, `InviteeRule` |
| Concrete strategies | `CapacityRule`, `FeatureRule`, `RoomOpenRule` (CR-01), `RoomFreeRule` (room rules); `AvailabilityRule`, `NoConflictRule` (invitee rules) |
| Context | `SchedulingService`, which holds the two ordered rule lists |
| Shared input | `Schedule`, a read-only snapshot of the existing events, availability and room closures |

Each rule returns `Optional.empty()` when it passes, or the reason it fails. For example:

```java
public class CapacityRule implements RoomRule {
    @Override
    public Optional<String> check(Event event, Room room, AvailabilityInterval slot, Schedule schedule) {
        int invitees = event.details().inviteeIds().size();
        if (room.capacity() >= invitees) {
            return Optional.empty();
        }
        return Optional.of("room holds " + room.capacity() + ", event invites " + invitees);
    }
}
```

### 1.3 How it runs

```mermaid
sequenceDiagram
    participant CLI as CampusPlanCli
    participant S as SchedulingService
    participant R as Room rules (in order)
    participant I as Invitee rules
    CLI->>S: suggest("E001")
    S->>S: take a Schedule snapshot of the events, availability and closures
    loop every 30-minute start in the window, then every room
        S->>R: check(event, room, slot, schedule)
        R-->>S: first failure reason, or none
        alt a room rule failed
            S->>S: count as rejected for the room
        else every room rule passed
            loop every invitee
                S->>I: check(invitee, slot, schedule)
                I-->>S: failure reasons, or none
            end
            alt fewer eligible than the minimum
                S->>S: count as rejected for attendance
            else enough eligible
                S->>S: keep as a Suggestion (eligible list and reasons)
            end
        end
    end
    S->>S: rank: most eligible, earliest time, fewest unused seats, room ID
    S-->>CLI: SuggestionResult (top 5, rejected for room, rejected for attendance)
```

- The room rules run in the order capacity, features, room open, room free, and the first failure decides the rejection. This makes the brief's "room failures first" counting rule a property of the list order.
- An invitee who fails both invitee rules gets both reasons, joined by `; `.
- `confirm` (FR-05) runs the same rules again on the chosen suggestion before saving, so a stale suggestion is rejected with the rule's reason.
- `recordResponse` and `eligibleCount` (FR-06) reuse the invitee rules, with the event itself left out of the snapshot so it doesn't conflict with itself.
- CR-01 needed one new class, `RoomOpenRule`, which fails with `room closed 14:00-16:00` when the room has a closure overlapping the candidate time. Suggestions, confirmations and the rejection counts respect closures with no other change. `recordResponse` checks the event's own room separately, because the invitee rules don't see the room.
- CR-02 shares the private `generateSuggestions` method between original scheduling and replacement suggestions. Replacement suggestions exclude the event's current room and time combination.
- `suggestReplacements` uses a snapshot that excludes only the event being rescheduled. Other reservations, accepted commitments, availability restrictions and room closures still apply.
- `previewReplacement` and `confirmReplacement` reuse the existing room and invitee rules to validate the proposed replacement against current data.
- CR-02 required no additional strategy implementations and preserves the existing ranking algorithm and rejection counts.

### 1.4 Why Strategy, and what it costs

| | |
|---|---|
| **Benefits** | Each rule is a few lines and is unit-tested on its own, including its boundaries. The explanation text comes straight from the rule that failed, so it can't drift from the check. FR-05 and FR-06 reuse the rules instead of copying them. CR-01 added `RoomOpenRule` without changing the ranking code. CR-02 reuses all six strategies for replacement suggestions, preview and confirmation without duplicating validation logic. |
| **Costs** | Six small classes and two interfaces instead of one method, and one more step to follow when reading `suggest`. The rules must not depend on each other, because the order only decides which reason is reported first. CR-02 also requires careful snapshot exclusion so that only the event being rescheduled is ignored. |
| **Simpler alternative considered** | One `suggest` method with an `if` per rule. It is shorter for a fixed set of rules, but each new rule edits the most complex method, the reasons are built in several places, and FR-06 would need its own copy of the availability and conflict checks. |

### 1.5 Tests

| Test class | What it shows |
|---|---|
| `CapacityRuleTest`, `FeatureRuleTest`, `RoomFreeRuleTest`, `AvailabilityRuleTest`, `NoConflictRuleTest` | Each rule on its own, with boundaries: capacity equal to the invitee count passes and one short fails; adjacent bookings (13:00-14:00 next to 14:00-15:00) pass and four kinds of overlap fail; PENDING and DECLINED responses never conflict |
| `SchedulingServiceTest` | The brief's section 3 acceptance table, tie-break order, the same result in 10 repeated searches, opening-hour boundaries, the no-result counts, and FR-06 response validation |
| `SchedulingServiceConfirmTest` | A suggestion that became stale (room booked since, too few eligible since) is rejected by the same rules and nothing is saved |
| `RoomOpenRuleTest`, `SchedulingServiceClosureTest` | CR-01: overlapping closures reject a room and touching ones don't; closed candidates count as room rejections; a suggestion made before a closure is rejected on confirm |
| `SchedulingPerformanceTest` | Brief NFR-03: with 20 invitees, 20 rooms, 7 days and 100 existing events, suggestions finish within 2 seconds |
| `CampusPlanCliSuggestionAcceptanceTest` | The explanation the organizer sees in the CLI |
| `ReplacementSuggestionTest` (14 tests) | CR-02: original planning constraints, exclusion of the current reservation and accepted commitments, other event conflicts, closure restrictions and read-only suggestion generation |
| `ReplacementPreviewTest` (25 tests) | CR-02: eligibility recalculation, preview consequences, confirmation revalidation, changed room availability, new closures and preservation of the original event when confirmation fails |

## 2. Command: undo and redo

### 2.1 Problem

FR-08 needs undo and redo for at least 20 successful changes in a session. A new change after an undo clears redo. Failed operations and exports must not be recorded. Undoing a confirmation must restore DRAFT and free the room in one step, and the restored state must still be there after a restart.

Without a pattern, every CLI handler would need its own undo code, the history would be spread across the user interface, and there would be no single place to make sure failed changes are left out.

CR-02 (FR-10) requires a confirmed replacement to update the reservation, attendance responses and rescheduling history as one reversible operation. Undo must restore the complete original event, and redo must restore the complete replacement. Previewing or discarding a replacement must not enter the command history.

### 2.2 Structure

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
        -description String
        -before T
        -after T
        -save Consumer~T~
        -delete Consumer~T~
        +create(description, created, save, delete)$ SaveRecordCommand
        +replace(description, before, after, save)$ SaveRecordCommand
        +execute()
        +undo()
        +describe() String
    }
    class StudentRepository {
        «interface»
    }
    class AvailabilityRepository {
        «interface»
    }
    class EventRepository {
        «interface»
    }
    class ClosureRepository {
        «interface»
    }
    SaveRecordCommand ..|> Command
    CommandHistory "1" o-- "0..*" Command : undo and redo stacks
    CampusPlanCli --> CommandHistory : undo() / redo()
    StudentService --> CommandHistory : run(command)
    AvailabilityService --> CommandHistory : run(command)
    EventService --> CommandHistory : run(command)
    SchedulingService --> CommandHistory : run(command)
    ClosureService --> CommandHistory : run(command)
    SaveRecordCommand ..> StudentRepository : save / delete
    SaveRecordCommand ..> AvailabilityRepository : save / delete
    SaveRecordCommand ..> EventRepository : save / delete
    SaveRecordCommand ..> ClosureRepository : save / delete
```

| Role | Class |
|---|---|
| Command interface | `application.command.Command` (`execute`, `undo`, `describe`) |
| Concrete command | `application.command.SaveRecordCommand`, which keeps the immutable record before and after the change |
| Invoker | `application.command.CommandHistory`, which keeps the undo and redo stacks |
| Clients | `StudentService`, `AvailabilityService`, `EventService`, `SchedulingService` and `ClosureService` (CR-01), which build a command once the rules pass |
| Receivers | The repositories, reached through the `save` and `delete` method references the command holds |
| Caller of undo and redo | `CampusPlanCli`, menu options 19 and 20 |

The concrete command is small, because every domain record is immutable:

```java
@Override
public void execute() {
    save.accept(after);
}

@Override
public void undo() {
    if (before == null) {
        delete.accept(after);   // undo a create
    } else {
        save.accept(before);    // undo an edit, schedule, cancel or response
    }
}
```

### 2.3 How it runs

```mermaid
sequenceDiagram
    participant CLI as CampusPlanCli
    participant S as SchedulingService
    participant C as SaveRecordCommand
    participant H as CommandHistory
    participant Repo as EventRepository
    CLI->>S: confirm("E001", suggestion)
    S->>S: build the SCHEDULED event, check the rules again
    S->>C: replace("Schedule event E001 ...", draft, scheduled, events::save)
    S->>H: run(command)
    H->>C: execute()
    C->>Repo: save(scheduled)
    H->>H: push on undo stack, clear redo stack
    S-->>CLI: scheduled event
    Note over CLI,Repo: Later, the organizer chooses 19 (Undo)
    CLI->>H: undo()
    H->>C: undo()
    C->>Repo: save(draft)
    H->>H: move from undo stack to redo stack
    H-->>CLI: "Schedule event E001 ..."
    CLI->>CLI: print "Undone: Schedule event E001 ..."
```

- A service only calls `history.run` after its rules pass, and `run` only records the command if `execute` succeeds. A rejected or failed change is never recorded.
- The room and time are stored on the event record, so undoing a confirmation restores DRAFT and frees the room with one command.
- Undo and redo save through the normal repositories, so the data file always holds the restored state, and a failed save during undo is reported like any other storage error and the command stays where it was.
- Reading, listing and exporting a roster never go through the history.
- CR-01 closures needed no new command class. A room's closures are one record, so adding or removing a closure is one `SaveRecordCommand`, and undoing it changes the NEEDS_REPLAN flag straight away, because the flag is worked out from the current closures.
- CR-02 stores the current reservation, attendance responses and rescheduling history within the same immutable event record.
- `confirmReplacement` constructs the complete replacement event after revalidation and saves it through `SaveRecordCommand.replace` and `CommandHistory.run`.
- Undo restores the original event, including its reservation, responses and history. Redo restores the complete replacement event.
- Replacement suggestions, previews, discarded previews and history viewing remain outside the command history. Failed confirmations leave both command stacks unchanged.
- Rescheduling history survives restart as part of the saved event record, while the undo and redo command stacks remain session-based.

### 2.4 Why Command, and what it costs

| | |
|---|---|
| **Benefits** | One undo and redo mechanism for every kind of change. The history can be tested without the CLI. Immutable records make the before and after snapshots cheap: a command only keeps two references. Each command has a description, so the CLI can say what was undone. |
| **Costs** | Every change has to be routed through `CommandHistory`. A route that is forgotten breaks undo for that operation without any error, so there has to be a test for every kind of change. |
| **Simpler alternative considered** | Memento: copy the whole data store before every change and restore it on undo. It is always correct, but it copies everything for every change and can't describe what is being undone. |
| **Not required** | A composite command was originally considered for user actions that change several records. CR-02 does not require one because the reservation, attendance responses and rescheduling history belong to the same immutable event record. A single `SaveRecordCommand` replaces and restores the complete event atomically. |

### 2.5 Tests

| Test class | What it shows |
|---|---|
| `CommandHistoryTest` | Undo newest first, redo in the original order, a new change clears redo, 25 changes undone and redone, a failed command is not recorded, "Nothing to undo." and "Nothing to redo.", a failed undo or redo can be retried |
| `UndoRedoIntegrationTest` | Every student, availability and event change undone and redone over a real data file; 20 mixed changes undone back to empty and redone; the restored state reloaded after a restart |
| `ScheduleUndoTest` | Undoing a confirmation restores DRAFT and frees the room; undoing a cancellation; undoing and redoing attendance responses |
| `CampusPlanCliUndoAcceptanceTest` | Options 19 and 20 through the CLI, with exports and rejected input left out of the history |
| `ClosureServiceTest`, `CampusPlanCliClosureAcceptanceTest` | CR-01: adding and removing a closure undone and redone, with the NEEDS_REPLAN flag following |
| `ReplacementPreviewTest` | CR-02: complete replacement undo and redo, restoration of flagged events, preservation of earlier history and rejected confirmations remaining outside command history |
| `ReschedulingPersistenceTest` | CR-02: restored event state survives restart, rescheduling history persists and failed replacement saves leave memory, stored data and command history unchanged |
| `CampusPlanCliReschedulingAcceptanceTest` | CR-02: replacement confirmation, discarded previews, history viewing, undo and redo through the CLI |

CR-02 introduced 75 automated tests across the domain, scheduling, persistence and CLI layers. The final successful test run on `feat/CR-02` on 2026-12-08 completed all 554 tests with zero failures, errors or skipped tests. Detailed acceptance criteria and test mappings are recorded in `requirements-p3.md` and `traceability.csv`.

## 3. Supporting patterns (not counted)

- **Repository.** `StudentRepository`, `RoomRepository`, `AvailabilityRepository`, `EventRepository` and `ClosureRepository` hide storage from the services. There are in-memory versions for tests and `JsonDataStore` for the real file. The brief requires this, so we don't count it as one of our two patterns.
- **Immutable value objects.** Every domain record (`Student`, `Room`, `Event`, `AvailabilityInterval`, `ReschedulingHistoryEntry` and so on) is a Java record that checks its own rules in its constructor. This makes the Command snapshots safe to keep. CR-02 also uses immutable rescheduling history and replacement previews so that historical responses cannot be changed and stale replacement consequences can be detected before confirmation.
