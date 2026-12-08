# CampusPlan Requirements: P3 Change Requests

This document covers the P3 change requests. It continues `requirements.pdf` (FR-01 to FR-03) and `requirements-p2.md` (FR-04 to FR-08), using the same layout: change-impact analysis, use cases, Given/When/Then acceptance criteria, then the migration approach and the decision record.

This version covers **CR-01: Room closures and affected events** (FR-09). CR-02 (FR-10) will be added in its own section.

The examples use the seed room catalogue (R01-R07) and the retained P2 data file `sample-data/campusplan-p2.json`. In that file, E001 is SCHEDULED in R01 on 2026-11-02 13:00-15:00 with S001 and S002 ACCEPTED, and E003 is SCHEDULED in R02 on 2026-11-05 10:00-11:30.

## CR-01 summary

The client asked for a way to record that a room is unexpectedly closed after events have been arranged:

- A closure is a room, a date and a start and end time, with the same rules as availability (30-minute boundaries, 08:00-22:00, start before end).
- An exact duplicate closure is rejected. Overlapping closures may both exist and behave as their union. A closure can be removed.
- Closures block new scheduling and new ACCEPTED responses for affected events. Existing bookings and responses stay recorded.
- Every SCHEDULED event that overlaps a closure is shown with a NEEDS_REPLAN flag, worked out from the current closures. Its status stays SCHEDULED, and it keeps its room and its participants' commitments until it is rescheduled (CR-02) or cancelled. Removing the last overlapping closure clears the flag. Cancelling an event releases its booking as usual.
- A P2 data file loads without manual edits, keeps all IDs and responses, starts with no closures and no rescheduling history, and is saved in the new format. The original is backed up before the first migrated save. Migration errors are reported without overwriting the original.

## 1. Change-impact analysis

### 1.1 What changes

| Area | File | Change | Why |
|---|---|---|---|
| Domain | `domain/RoomClosures.java` (new) | A record holding one room's closures as a list of `AvailabilityInterval`. Adding an exact duplicate is rejected; overlapping intervals are kept as separate entries (not merged, unlike `Availability`), so removing one leaves the other. `overlapping(slot)` returns the closures that overlap a time. | Reuses the interval rules, so closures can't break the 30-minute and opening-hour rules. One record per room fits the existing one-record undo (`SaveRecordCommand`). |
| Persistence | `persistence/ClosureRepository.java` (new), `InMemoryClosureRepository.java` (new) | Repository interface and in-memory version, like `AvailabilityRepository`. | Services stay independent of storage (Repository pattern, ADR-001). |
| Persistence | `persistence/JsonDataStore.java` | Format version 3: a `closures` list, and an empty `history` list on each event (filled by CR-02). Loads versions 1, 2 and 3. Backs up an older-version file before the first save in version 3. Checks every closure's room exists. | Migration requirement. |
| Application | `application/ClosureService.java` (new) | Add, remove and list closures; each add and remove goes through `CommandHistory`. Reports the SCHEDULED events each closure affects. | Keeps the rules out of the CLI (ADR-001); closures can be undone (FR-08). |
| Application | `application/scheduling/RoomOpenRule.java` (new) | A `RoomRule` that fails if the room has a closure overlapping the candidate time, with the reason "room closed 13:00-15:00". Added to `ROOM_RULES` after `FeatureRule` and before `RoomFreeRule`. | Closures block suggestions (FR-04) and confirmations (FR-05) through the existing Strategy rules, with no change to the ranking code. |
| Application | `application/scheduling/Schedule.java` | Holds the closures, with `closuresOverlapping(roomId, slot)`. | The rules read only from the snapshot. |
| Application | `application/scheduling/SchedulingService.java` | `recordResponse` rejects ACCEPTED when the event's own room and time overlap a closure. New `closuresAffecting(eventId)`, `needsReplan(eventId)` and `flaggedEvents()`. | Closures block acceptance. The flag is derived, never stored. |
| UI | `ui/CampusPlanCli.java` | New options 21 (Add room closure), 22 (Remove room closure) and 23 (List room closures). The event list shows `SCHEDULED NEEDS_REPLAN`, and the event view adds a `Needs replan:` line naming the closures that cause it. | Organizer access. |
| UI | `Main.java` | Wires `ClosureService` and passes closures into `SchedulingService`. | |
| Docs | `README.md`, `design.md`, `traceability.csv`, `test-strategy.md`, `changelog.md` | New menu options, format version 3, backup file, decision record, test rows. | Documentation must match the code. |

### 1.2 What does not change

- **Booked rooms and commitments.** `RoomFreeRule` and `NoConflictRule` are unchanged, so a flagged event still occupies its room and its ACCEPTED invitees still can't accept another overlapping event.
- **Event status.** No new status. NEEDS_REPLAN is shown next to SCHEDULED and is never saved.
- **Existing responses.** Adding a closure never changes a response. DECLINED and PENDING can still be recorded on a flagged event.
- **Cancelling.** `SchedulingService.cancel` is unchanged. A cancelled event is not SCHEDULED, so it is never flagged.

### 1.3 Regression risks

| Risk | Where | How it is covered |
|---|---|---|
| A new room rule changes FR-04 results or rejection counts when there are no closures | `SchedulingService.suggest` | The full FR-04 and FR-05 suites run unchanged; with no closures, `RoomOpenRule` always passes. |
| Changing the format version breaks loading of P1 and P2 files | `JsonDataStore.parse` and `validate` | Load tests for a version 1 file, the bundled samples, and the retained `campusplan-p2.json`, checking every ID and response. |
| The version error message changes from "expected 1 to 2" | `JsonDataStoreTest#rejectsUnknownFormatVersion` | That test only checks the message names the version. `JsonDataStoreMigrationTest#newerVersionIsRefused` checks "expected 1 to 3" and that a version 4 file is refused unchanged. |
| The backup is skipped, or overwrites an earlier backup | `JsonDataStore.persist` | Tests for the backup's contents, a second save making no second backup, and an existing backup never being replaced. |
| Menu numbers shift for existing options | `CampusPlanCli` menu tests | New options are added after 20, so 0-20 keep their numbers. |
| Acceptance blocked on an unaffected event | `recordResponse` | Tests that a closure on another room, or at an adjacent time (15:00-16:00 next to an event at 13:00-15:00), does not block acceptance. |
| Undo of a closure leaves the flag wrong | `CommandHistory`, `needsReplan` | Tests that undoing an add clears the flag and undoing a remove brings it back. |

## 2. Use cases

### UC-14 Record and remove room closures

| Item | Details |
|---|---|
| Requirement | FR-09 (CR-01) |
| Goal | Record that a room can't be used at a certain time, so nothing new is booked there, and remove the closure when the room reopens. |
| Trigger | The organizer chooses 21 (Add room closure), 22 (Remove room closure) or 23 (List room closures). |
| Success end condition | The closure is saved, or removed, and the events it affects are shown. |
| Failure end condition | No closure, event or response changes. |

Main flow (adding a closure):

1. The organizer chooses 21 and enters the room ID (R01), the date (2026-11-02), the start time (14:00) and the end time (16:00), in the same formats as availability.
2. The system checks the room exists as soon as its ID is entered, then that the interval follows the availability rules.
3. The system checks R01 does not already have exactly this closure.
4. The system saves the closure and prints `Closed R01 Maple Hall 101 on 2026-11-02 14:00-16:00.`
5. The system lists the SCHEDULED events the closure affects, for example `Needs replan: E001 Capstone project meeting (R01, 2026-11-02 13:00-15:00)`, or `No scheduled events are affected.`

Alternate flows:

- 3a. The new closure overlaps an existing closure in the same room without being identical (for example 15:00-17:00 next to 14:00-16:00). Both are kept, and together they block 14:00-17:00.
- A1. Remove (option 22). The organizer enters the same four values. The system removes that exact closure, prints `Reopened R01 Maple Hall 101 on 2026-11-02 14:00-16:00.`, and lists any events whose flag has cleared. Events still covered by another closure stay flagged.
- A2. List (option 23). The system lists every closure by room ID, then date and start time, each with the SCHEDULED events it affects. With no closures it prints `No room closures.`

Exceptions (each prints an `Error:` line, and nothing changes):

- 2a. The room doesn't exist: `Error: No room with ID R99.` The date and times are not asked for.
- 2b. The date or time is invalid. The messages are the same as for availability, for example `Error: Times must be on a 30-minute boundary, such as 09:00 or 09:30.`
- 3b. The closure already exists: `Error: R01 is already closed on 2026-11-02 14:00-16:00.`
- A1a. There is no closure with exactly those values: `Error: R01 has no closure on 2026-11-02 14:00-16:00.`
- 4a. The save fails. The closure isn't added and an `Error:` line gives the reason (UC-07).

### UC-15 See and respect events affected by a closure

| Item | Details |
|---|---|
| Requirement | FR-09 (CR-01) |
| Goal | See which arranged events need a new room or time, without losing their booking or anyone's response. |
| Trigger | The organizer lists or views events, asks for suggestions, schedules an event, or records a response. |
| Success end condition | Affected events are flagged NEEDS_REPLAN, and no new booking or acceptance uses a closed room. |
| Failure end condition | No booking or response changes. |

Main flow:

1. R01 is closed on 2026-11-02 14:00-16:00 (UC-14).
2. The organizer lists events (option 13). E001 is shown as `SCHEDULED NEEDS_REPLAN`.
3. The organizer views E001 (option 12). It still shows `Room and time: R01 Maple Hall 101, 2026-11-02 13:00-15:00`, every response as before, and `Needs replan: R01 is closed 14:00-16:00 on 2026-11-02.`
4. The organizer asks for suggestions for another draft on 2026-11-02. R01 is not suggested for any time overlapping 14:00-16:00, and those candidates are counted as rejected for the room.

Alternate flows:

- 2a. The status filter SCHEDULED still lists flagged events, since their status is SCHEDULED.
- 4a. A suggestion for R01 at 14:00 was shown before the closure was added. Confirming it is rejected: `Error: That suggestion is no longer valid: room closed 14:00-16:00.`
- A1. The organizer records DECLINED or PENDING for an invitee of E001. It is saved as usual.
- A2. The last closure overlapping E001 is removed. E001 is no longer flagged.
- A3. The organizer cancels E001 (UC-10). It becomes CANCELLED, R01 is released, and it is no longer flagged.

Exceptions (each prints an `Error:` line, and nothing changes):

- A4. The organizer records ACCEPTED for S004 (PENDING) on E001: `Error: Cannot accept event E001: R01 is closed 14:00-16:00 on 2026-11-02.`

### UC-16 Open a data file saved by an earlier release

| Item | Details |
|---|---|
| Requirement | FR-09 (CR-01) |
| Goal | Keep using P1 and P2 data in P3 without editing the file by hand, and without any risk of losing it. |
| Trigger | The organizer starts CampusPlan with a data file in format version 1 or 2. |
| Success end condition | All records load with their original IDs and responses, with no closures and no rescheduling history. The first save writes format version 3, after a backup of the original. |
| Failure end condition | The original file is unchanged. |

Main flow:

1. The organizer starts CampusPlan with the P2 file (format version 2).
2. The system loads every room, student, availability interval, event and response, keeping their IDs. Closures and each event's rescheduling history start empty.
3. The system shows the main menu. Nothing has been written yet.
4. The organizer makes their first change, for example adding a closure.
5. Before saving, the system copies the original file to `campusplan.json.v2-backup`.
6. The system saves all data in format version 3.

Alternate flows:

- 1a. The file is format version 1 (P1). It loads the same way, and the backup is named `campusplan.json.v1-backup`.
- 1b. The file is already format version 3. No backup is made.
- 4a. The organizer quits without changing anything. Nothing is written, and the file stays in version 2.
- 5a. A backup with that name already exists. It is kept, and the new backup gets a timestamp added to its name.
- 6a. Later saves in the same session make no further backups, because the file is now version 3.

Exceptions:

- 2a. The file is damaged, breaks a rule, or refers to a missing record. The system reports it the same way as UC-01 (exceptions 3c and 3d). The original is never overwritten, and setting it aside still needs `YES`.
- 2b. The file is from a newer release (format version 4 or higher). It is refused and left unchanged (UC-01, 3e).
- 5b. The backup can't be written. The system prints an `Error:` line, does not save, and leaves the original unchanged. The change is not applied.

## 3. Acceptance criteria

### AC-14 Record and remove room closures (UC-14)

User story: As the organizer, I want to record when a room is closed so that nothing new is booked there, and remove the closure when it reopens.

- **AC-14.1** Given R01 with no closures, when the organizer closes R01 on 2026-11-02 14:00-16:00, then the closure is saved and `Closed R01 Maple Hall 101 on 2026-11-02 14:00-16:00.` is printed.
- **AC-14.2** Given R01 is closed on 2026-11-02 14:00-16:00, when the organizer adds the same closure again, then `Error: R01 is already closed on 2026-11-02 14:00-16:00.` is printed and there is still exactly one such closure.
- **AC-14.3** Given R01 is closed 14:00-16:00, when the organizer adds 15:00-17:00 on the same day, then both closures are kept, and a 60-minute candidate in R01 at any start from 13:30 to 16:30 is rejected.
- **AC-14.4** Given closures of 14:00-16:00 and 15:00-17:00 on R01, when the organizer removes 14:00-16:00, then 15:00-17:00 remains and R01 is still closed 15:00-17:00.
- **AC-14.5** Given R01 is closed 14:00-16:00, when the organizer adds 16:00-17:00, then both are kept, and they block 14:00-17:00 together.
- **AC-14.6** Given no closure of R01 on 2026-11-02 14:00-16:00, when the organizer removes it, then `Error: R01 has no closure on 2026-11-02 14:00-16:00.` is printed and nothing changes.
- **AC-14.7** Given the closure prompts, when the organizer enters room R99, then `Error: No room with ID R99.` is printed and nothing is saved.
- **AC-14.8** Given the closure prompts, when the organizer enters 14:15, 15:00-15:00, or 07:30-09:00, then the same error as for availability is printed and nothing is saved.
- **AC-14.9** Given closures in several rooms, when the organizer lists closures, then they are listed by room ID, date and start time, each with the SCHEDULED events it affects.
- **AC-14.10** Given no closures, when the organizer lists closures, then `No room closures.` is printed.
- **AC-14.11** Given a closure was just added, when the organizer undoes, then the closure is gone; when the organizer redoes, it is back.
- **AC-14.12** Given a closure was just removed, when the organizer undoes, then the closure is back.
- **AC-14.13** Given closures, when CampusPlan is restarted, then every closure is still there.
- **AC-14.14** Given a rejected closure (duplicate, unknown room or invalid time), when the organizer undoes, then the last successful change is undone instead.

### AC-15 See and respect events affected by a closure (UC-15)

User story: As the organizer, I want to see which arranged events are hit by a closure, and be stopped from booking a closed room, so that I can replan without losing anyone's response.

Setup: the retained P2 file, where E001 is SCHEDULED in R01 on 2026-11-02 13:00-15:00 with S001 and S002 ACCEPTED.

- **AC-15.1** Given the setup, when R01 is closed on 2026-11-02 14:00-16:00, then the closure message names E001 as needing a replan.
- **AC-15.2** Given that closure, when the organizer lists events, then E001 is shown as `SCHEDULED NEEDS_REPLAN`, and E003 (in R02) is not flagged.
- **AC-15.3** Given that closure, when E001 is viewed, then its status is SCHEDULED, its room and time are unchanged, its responses are unchanged, and the view names the closure that affects it.
- **AC-15.4** Given a closure of R01 on 2026-11-02 15:00-16:00, which only touches E001's 13:00-15:00 booking, when events are listed, then E001 is not flagged.
- **AC-15.5** Given a closure of R02 on 2026-11-02 13:00-15:00, when events are listed, then E001 (in R01) is not flagged.
- **AC-15.6** Given two closures that both overlap E001, when one is removed, then E001 is still flagged; when the other is removed too, E001 is no longer flagged.
- **AC-15.7** Given E001 is flagged, when it is cancelled with `YES`, then it is CANCELLED, R01 is released at 13:00-15:00, and it is no longer flagged.
- **AC-15.8** Given E001 is flagged, when suggestions are generated for another draft on 2026-11-02, then R01 is not suggested at any time overlapping 13:00-15:00 (still booked by E001) or 14:00-16:00 (closed).
- **AC-15.9** Given R01 is closed on 2026-11-03 13:00-15:00, when suggestions are generated for a draft on that day, then R01 at any overlapping time is rejected for the room with the reason `room closed 13:00-15:00`, and R01 at 15:00-16:00 can still be suggested.
- **AC-15.10** Given a suggestion for R01 that was shown before R01 was closed at that time, when it is confirmed, then it is rejected with `That suggestion is no longer valid: room closed ...` and no record changes.
- **AC-15.11** Given E001 is flagged, when S004 is recorded as ACCEPTED, then an error says R01 is closed, and S004 stays PENDING.
- **AC-15.12** Given E001 is flagged, when S001 is recorded as DECLINED, then it is saved, and S001's commitment is released.
- **AC-15.13** Given E001 is flagged, when S001 (already ACCEPTED) is listed in the roster export, then their response is still ACCEPTED.
- **AC-15.14** Given E001 is flagged, when S001 tries to accept another event overlapping 13:00-15:00, then it is rejected, because S001's commitment to E001 is kept.
- **AC-15.15** Given a closure was just added that flagged E001, when the organizer undoes, then E001 is no longer flagged.
- **AC-15.16** Given closures, when CampusPlan is restarted, then the same events are flagged.
- **AC-15.17** Given no closures, when any FR-04 to FR-08 test runs, then its result is the same as at the `p2` tag.

### AC-16 Open a data file saved by an earlier release (UC-16)

User story: As the organizer, I want my P2 data to open in P3 without changes so that I don't lose any work, and I want a copy kept in case the upgrade goes wrong.

- **AC-16.1** Given `sample-data/campusplan-p2.json` (version 2), when CampusPlan starts with a copy of it, then every student, availability interval, event, booking and response loads with the same IDs and values, there are no closures, and every event's rescheduling history is empty.
- **AC-16.2** Given a version 2 file, when CampusPlan starts and the organizer quits without a change, then the file is byte-for-byte unchanged and no backup exists.
- **AC-16.3** Given a version 2 file, when the first change is saved, then `campusplan.json.v2-backup` holds the original bytes exactly, and the data file is version 3.
- **AC-16.4** Given a version 2 file after its first migrated save, when another change is saved, then no second backup is made.
- **AC-16.5** Given `campusplan.json.v2-backup` already exists, when a version 2 file is migrated, then the existing backup is unchanged and the new backup has a timestamp in its name.
- **AC-16.6** Given a version 1 file (P1), when the first change is saved, then `campusplan.json.v1-backup` holds the original and the data file is version 3.
- **AC-16.7** Given a version 3 file, when a change is saved, then no backup is made.
- **AC-16.8** Given the backup can't be written (for example a read-only folder), when the first change is saved, then an `Error:` line is shown, the change is not applied, and the original file is unchanged.
- **AC-16.9** Given a version 2 file that is damaged or breaks a rule, when CampusPlan starts, then the error names the file and the problem, and the file is unchanged.
- **AC-16.10** Given a version 3 file with a closure for a room that doesn't exist, the same closure twice, or two closure entries for one room, when CampusPlan starts, then it is reported as corrupt and the file is unchanged.
- **AC-16.11** Given a version 4 file, when CampusPlan starts, then it is refused as written by a newer release, and the file is unchanged.
- **AC-16.12** Given the bundled sample datasets (version 1), when one is loaded into an empty application, then it loads as before, is saved in version 3, and no backup is made, because there was no earlier data file.
- **AC-16.13** Given a migrated file, when CampusPlan is restarted, then it loads as version 3 with the same records.

## 4. Migration approach

1. **Read every supported version.** `JsonDataStore` accepts format versions 1, 2 and 3. Version 1 and 2 files have no `closures` list and no `history`; a missing `closures` list is read as empty, and every event starts with empty history, so these files load without edits. Any other version is refused without touching the file, as now.
2. **Validate before anything else.** The existing load checks still run on migrated data: every reference must exist, and every record must pass the same rules as typed input. A version 3 file must also have closures for known rooms, with no exact duplicate closure and at most one closure entry per room. Any failure goes through the existing corrupt-file path (`CorruptDataPrompt`): quit by default, or set the file aside after `YES`. The original is never overwritten.
3. **Remember whether the file needs a backup.** If the file it read is version 1 or 2, the store remembers that version until the backup is made. Opening a file never writes it.
4. **Back up on the first migrated save.** In `persist`, if the file was version 1 or 2 and no backup has been made yet, the original file is copied to `campusplan.json.v<old version>-backup` before the temporary file is written. An existing backup is never replaced: a timestamp is added to the new one's name. If the copy fails, `persist` throws `StorageException`, the in-memory change is rolled back (existing behaviour), and the original is untouched.
5. **Save in version 3.** The normal temporary-file-and-move save then writes version 3. Once the backup is made it is never made again in that session, and the file is now version 3, so later sessions make none either.
6. **Seed data.** Loading a bundled sample into an empty application is not a migration (there is no original file), so no backup is made. The samples stay version 1, which also keeps version 1 loading under test.
7. **Evidence.** The retained `sample-data/campusplan-p2.json` is never modified. The migration tests and the closure acceptance tests copy it into a JUnit temporary folder and work on the copy (AC-16.1 to AC-16.5, AC-16.7, AC-16.9 and AC-16.13, and AC-15).

The version 3 file adds:

```json
{
  "formatVersion" : 3,
  "closures" : [ {
    "roomId" : "R01",
    "intervals" : [ { "date" : "2026-11-02", "start" : "14:00", "end" : "16:00" } ]
  } ],
  "events" : [ { "id" : "E001", "history" : [ ] } ]
}
```

Only the new fields are shown. Every other field is unchanged from version 2. The contents of a `history` entry are defined by CR-02. CR-01 only adds the empty list, so both change requests share one format version and one migration.

## 5. Decision record

### ADR-006: Store closures per room and derive NEEDS_REPLAN

| | |
|---|---|
| **Status** | Accepted (P3, CR-01). Also recorded in `design.md` section 4. |
| **Context** | CR-01 needs closures that block new bookings and acceptances, a NEEDS_REPLAN flag that clears as soon as the last overlapping closure is removed, undo for closure changes (FR-08), and loading of P2 files with a backup. Booked events must keep their room, status and responses. |
| **Alternatives** | 1. Store NEEDS_REPLAN on the event when a closure is added. This is simple to display, but every closure add, remove, undo and redo must find and update the right events, and a missed case leaves a wrong flag saved in the file. 2. Add a NEEDS_REPLAN event status. The brief requires the status to stay SCHEDULED, and every status check in FR-05 to FR-08 would change. 3. Store each closure as its own record with an ID. This allows removal by ID, but adds an ID sequence, and a room's closures would be spread over many records. 4. Store one closure record per room, and work out the flag from the current closures whenever it is shown (chosen). |
| **Decision** | `RoomClosures(roomId, intervals)` is saved per room through a `ClosureRepository`, like availability per student, but overlapping intervals are not merged, so each closure can be removed on its own. A closure is identified by its room and exact interval, so a duplicate is simply the same values twice. NEEDS_REPLAN is calculated by `SchedulingService` from the SCHEDULED events and the current closures, and is never saved. Closures are applied by a new `RoomOpenRule` in the existing room rule list (Strategy), and by one check in `recordResponse`. The data file moves to version 3, with closures and an empty per-event history, and an older file is backed up before its first version 3 save. |
| **Consequences** | The flag can never be out of date, including after undo, redo and restart, because nothing about it is stored. Adding or removing a closure changes one record, so the existing `SaveRecordCommand` undoes it. Suggestions and confirmations respect closures without changes to the ranking code. Showing the flag means checking each scheduled event against its room's closures, which is quick at the brief's sizes (100 events). Removing a closure needs the exact values it was added with, which option 23 shows. Removing a room's last closure leaves an empty record for that room, as removing all of a student's availability does; an empty record does not count as data, so the sample data is still offered to an otherwise empty application. |
| **Validation evidence** | 73 new tests: `RoomClosuresTest` (11), `RoomOpenRuleTest` (9), `SchedulingServiceClosureTest` (16), `ClosureServiceTest` (10), `JsonDataStoreTest` (4 new, including a failed closure save), `JsonDataStoreMigrationTest` (10, on a copy of the retained `sample-data/campusplan-p2.json`) and `CampusPlanCliClosureAcceptanceTest` (13). All 479 tests passed on `feat/CR-01` on 2026-12-07, with 98.6% line coverage in `domain` and 99.3% across the application packages. Turning off the backup, `RoomOpenRule`, the acceptance check or the empty-record rule makes the matching tests fail. A run of the application on a copy of the P2 file showed the closure, the flag in the event list and view, the version 3 save and the `.v2-backup` file. |
