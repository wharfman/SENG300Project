# CampusPlan Requirements: P3 Change Requests

This document covers the P3 change requests. It continues `requirements.pdf` (FR-01 to FR-03) and `requirements-p2.md` (FR-04 to FR-08), using the same layout: change-impact analysis, use cases, Given/When/Then acceptance criteria, then the migration approach and the decision record.

This version covers both P3 change requests: **CR-01: Room closures and affected events** (FR-09) and **CR-02: Explain and confirm a replacement plan** (FR-10).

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

---

## CR-02 summary

The client asked for a way to replace an existing scheduled event's
reservation without losing the history of its previous plans:

- Replacement suggestions use the event's original invitees,
  duration, required features, minimum attendance and date window.
- The current room and time combination is excluded. Only the
  event's own reservation and accepted commitments are ignored
  when evaluating replacements.
- All other room reservations, participant conflicts, availability
  requirements and room closures continue to apply.
- Before confirmation, the organizer sees the original and proposed
  reservations, eligible students, students losing eligibility and
  attendance responses that would change.
- Confirmation revalidates the replacement before saving it.
  A changed date or time resets all responses to PENDING.
  A room-only change preserves existing responses.
- The previous reservation and attendance responses are retained
  in read-only rescheduling history.
- Discarding a preview or failing confirmation changes nothing.
- Undo and redo restore the complete event, including its
  reservation, responses and history, as one operation.
- Current reservations, responses, closures and rescheduling
  history survive application restart.
- No real notifications are sent.

## 6. CR-02 change-impact analysis

### 6.1 What changes

| Area | File | Change | Why |
|---|---|---|---|
| Domain | `domain/ReschedulingHistoryEntry.java` (new) | Immutable record containing the previous room, time and attendance responses. | Retains the original plan without allowing historical responses to be modified. |
| Domain | `domain/Event.java` | Adds rescheduling history and a `reschedule` method. Preserves responses for room-only changes and resets them for date or time changes. | Keeps event state and history together as one record. |
| Application | `application/scheduling/SchedulingService.java` | Adds replacement suggestions, preview and confirmation. Reuses existing scheduling rules while excluding the event's own reservation and commitments. | Avoids duplicating scheduling logic and preserves existing constraints. |
| Application | `application/scheduling/ReplacementPreview.java` (new) | Holds the original event, proposed reservation, students losing eligibility and responses that would change. | Allows the organizer to review consequences before confirmation. |
| Persistence | `persistence/JsonDataStore.java` | Saves and loads rescheduling history in format version 3. Validates historical room references, intervals and responses. | Preserves previous plans across restarts and supports migrated P2 data. |
| UI | `ui/CampusPlanCli.java` | Adds options 24 (Reschedule event) and 25 (View rescheduling history). Displays replacement suggestions, preview consequences and confirmation prompts. | Provides organizer access to the replacement workflow. |
| Docs | `README.md`, `design.md`, `traceability.csv`, `test-strategy.md`, `changelog.md` | Documents the replacement workflow, architecture decisions and verification evidence. | Keeps documentation consistent with the implementation. |

### 6.2 What does not change

- **Original planning constraints.** Invitees, duration, required
  features, minimum attendance and date window remain unchanged.
- **Scheduling rules.** Existing room and invitee rules continue
  to apply, including the room closure rule added in CR-01.
- **Event identity and status.** A rescheduled event keeps its ID
  and remains SCHEDULED.
- **Other events.** Their reservations and attendance commitments
  continue to be considered when evaluating replacements.
- **Undo and redo infrastructure.** The existing Command pattern
  is reused without introducing a separate command history.
- **Data format version.** CR-02 uses version 3 introduced by CR-01.
  No additional migration version is required.
- **Existing menu options.** Options 0-23 retain their numbers
  and behaviour.

### 6.3 Regression risks

| Risk | Where | How it is covered |
|---|---|---|
| Replacement suggestions conflict with the event's own reservation or commitments | `SchedulingService` | Tests verify that only the event being rescheduled is excluded from the scheduling snapshot. |
| Other reservations or participant commitments are incorrectly ignored | `SchedulingService` | Tests verify that conflicts involving other events still block replacements. |
| Replacement suggestions use closed rooms | `RoomOpenRule` | Tests cover overlapping closures, adjacent closures and replacement suggestions for flagged events. |
| A proposal becomes invalid after preview | `confirmReplacement` | Tests introduce new closures, reservations and availability changes before confirmation. |
| Attendance responses reset incorrectly | `Event.reschedule` | Tests distinguish room-only changes from date or time changes. |
| Discarding a preview changes saved data | `ReplacementPreview`, `CampusPlanCli` | Tests verify that the original event and saved file remain unchanged. |
| Undo or redo loses historical responses | `SaveRecordCommand`, `Event` | Tests verify restoration of the complete event and its history in one operation. |
| Restoring a closed reservation fails to restore NEEDS_REPLAN | `SchedulingService` | Automated and manual tests verify that undo restores the original closure flag. |
| Rescheduling history is lost after restart | `JsonDataStore` | Persistence and CLI acceptance tests verify current and historical reservations and responses after reopening the file. |
| A failed save partially applies a replacement | `JsonDataStore` | A forced save failure verifies that memory, disk and command history remain unchanged. |
| Existing P1 and P2 functionality breaks | Full regression suite | All 554 tests passed, including the 479 tests present before CR-02. |

## 7. CR-02 use cases

### UC-17 Explain and confirm a replacement plan

| Item | Details |
|---|---|
| Requirement | FR-10 (CR-02) |
| Goal | Replace a scheduled event's reservation while retaining its previous plan and attendance responses. |
| Trigger | The organizer chooses 24 (Reschedule event). |
| Success end condition | The replacement reservation is saved, attendance responses are updated as required, and the previous plan is retained in history. |
| Failure end condition | The original reservation, responses and history remain unchanged. |

Main flow:

1. The organizer chooses option 24 and enters the ID of a
   SCHEDULED event, for example E001.
2. The system displays the current reservation and whether
   the event needs replanning.
3. The system generates replacement suggestions using the
   original planning constraints, excluding only the event's
   own reservation and accepted commitments.
4. The organizer selects a replacement suggestion.
5. The system displays a preview containing:
   - Original room, date and time.
   - Proposed room, date and time.
   - Eligible students for the proposed reservation.
   - Students who would lose eligibility.
   - Attendance responses that would change.
6. The organizer enters `YES` to confirm the replacement.
7. The system revalidates the proposal against the current
   scheduling constraints and checks that the preview is
   still valid.
8. The system saves the replacement and previous plan as
   one operation.
9. The system prints a confirmation identifying the new
   reservation and confirms that the previous reservation
   and responses were saved in rescheduling history.

Alternate flows:

- 3a. No qualifying replacements exist. The system displays
  the result and rejection information. The original event
  remains unchanged and may be cancelled using option 16.
- 4a. The organizer leaves the selection blank. The replacement
  workflow ends without changing anything.
- 5a. The replacement changes only the room. The preview
  explains that existing attendance responses are preserved.
- 5b. The replacement changes the date or time. The preview
  explains that every response will become PENDING and lists
  the responses that would change.
- 6a. The organizer enters anything other than `YES`.
  The system prints `Replacement discarded; nothing changed.`
- A1. The organizer chooses option 19 to undo the replacement.
  The previous reservation, responses and history are restored.
  If the restored reservation overlaps a closure, NEEDS_REPLAN
  is shown again.
- A2. The organizer chooses option 20 to redo the replacement.
  The replacement reservation, responses and history are
  restored as one operation.

Exceptions:

- 1a. The event ID does not exist. An error is displayed
  and nothing changes.
- 1b. The event is DRAFT or CANCELLED. Replacement suggestions
  are rejected because only SCHEDULED events can be rescheduled.
- 4b. The organizer enters an invalid suggestion number.
  An error is displayed and nothing changes.
- 7a. A new closure, reservation or availability change makes
  the proposed replacement invalid. Confirmation is rejected
  and nothing changes.
- 7b. The original event or the consequences shown in the
  preview have changed. Confirmation is rejected so that
  the organizer must review a new preview.
- 8a. Saving fails. The original event, saved data and
  command history remain unchanged.

### UC-18 View rescheduling history

| Item | Details |
|---|---|
| Requirement | FR-10 (CR-02) |
| Goal | Review previous reservations and attendance responses without modifying historical information. |
| Trigger | The organizer chooses 25 (View rescheduling history). |
| Success end condition | Previous reservations and their attendance responses are displayed in chronological order. |
| Failure end condition | No event or historical record changes. |

Main flow:

1. The organizer chooses option 25 and enters an event ID.
2. The system retrieves the event and its rescheduling history.
3. The system displays each previous reservation in the
   order in which it was recorded.
4. For each previous reservation, the system displays its
   room, date, time and original attendance responses.
5. The system displays the current event status and, where
   applicable, its current reservation.
6. The organizer returns to the main menu without changing
   any event data.

Alternate flows:

- 2a. The event has never been rescheduled. The system
  displays that no rescheduling history exists.
- 3a. The event has been rescheduled multiple times. Every
  previous reservation is displayed in chronological order.
- 5a. The event has been cancelled. Its previous rescheduling
  history remains available.
- A1. CampusPlan is restarted. The same historical reservations
  and attendance responses remain available.

Exceptions:

- 1a. The event ID does not exist. An error is displayed
  and nothing changes.

## 8. CR-02 acceptance criteria

### AC-17 Explain and confirm a replacement plan (UC-17)

User story: As the organizer, I want to review and confirm a
replacement reservation so that I can recover from a room
closure or change an existing plan without losing its history.

- **AC-17.1** Given a SCHEDULED event, when replacement
  suggestions are requested, then the original invitees,
  duration, required features, minimum attendance and date
  window are used.

- **AC-17.2** Given a SCHEDULED event, when replacement
  suggestions are generated, then its current room and
  time combination is excluded.

- **AC-17.3** Given a SCHEDULED event, when replacements
  are evaluated, then its own reservation and accepted
  commitments do not block replacement suggestions.

- **AC-17.4** Given another event occupies a room or has
  overlapping accepted participant commitments, when
  replacements are evaluated, then those conflicts still apply.

- **AC-17.5** Given a room closure overlaps a proposed
  replacement, when suggestions are generated, then that
  replacement is rejected.

- **AC-17.6** Given a closure only touches the boundary of
  a proposed replacement, when suggestions are generated,
  then the closure does not block that replacement.

- **AC-17.7** Given a SCHEDULED event flagged NEEDS_REPLAN,
  when replacement suggestions are requested, then qualifying
  alternatives are offered without changing the original event.

- **AC-17.8** Given no qualifying replacements exist, when
  suggestions are requested, then the result is explained
  and the original event remains unchanged. The organizer
  may leave it unchanged or cancel it using option 16.

- **AC-17.9** Given a qualifying replacement, when the
  organizer selects it, then the preview shows the original
  and proposed room, date and time.

- **AC-17.10** Given a proposed replacement, when its preview
  is displayed, then eligible students and students losing
  eligibility are identified.

- **AC-17.11** Given a replacement that changes only the room,
  when its preview is displayed, then the organizer is told
  that attendance responses will be preserved.

- **AC-17.12** Given a replacement that changes the date or
  time, when its preview is displayed, then the organizer is
  told that every response will become PENDING and is shown
  which existing responses would change.

- **AC-17.13** Given a replacement preview, when the organizer
  enters anything other than YES, then the preview is discarded
  and the reservation, responses and history remain unchanged.

- **AC-17.14** Given replacement suggestions, when the
  organizer leaves the selection blank, then the workflow
  ends without changing any event data.

- **AC-17.15** Given a valid room-only replacement, when
  the organizer confirms it, then the room changes and
  every attendance response is preserved.

- **AC-17.16** Given a valid replacement with a changed date
  or time, when the organizer confirms it, then the reservation
  changes and every attendance response becomes PENDING.

- **AC-17.17** Given a replacement preview, when a new room
  closure, reservation or availability change makes the
  proposal invalid, then confirmation is rejected and
  nothing changes.

- **AC-17.18** Given a replacement preview, when the original
  event or the consequences shown in the preview change,
  then confirmation is rejected and a new preview is required.

- **AC-17.19** Given a confirmed replacement, when the same
  preview is submitted again, then it is rejected without
  creating another history entry.

- **AC-17.20** Given a confirmed replacement, when the
  organizer undoes it, then the previous reservation,
  attendance responses and history are restored together.

- **AC-17.21** Given an undone replacement, when the
  organizer redoes it, then the replacement reservation,
  responses and history are restored together.

- **AC-17.22** Given a replacement whose original reservation
  overlaps an existing closure, when the replacement is
  undone, then the restored event is flagged NEEDS_REPLAN.

- **AC-17.23** Given a DRAFT or CANCELLED event, when
  replacement suggestions are requested, then an error
  is displayed and the event remains unchanged.

- **AC-17.24** Given an unknown event ID or invalid replacement
  selection, when the organizer attempts to continue, then
  an error is displayed and nothing changes.

- **AC-17.25** Given a replacement confirmation whose save
  fails, then the original in-memory event, saved file and
  command history remain unchanged.

- **AC-17.26** Given a replacement preview that is discarded
  or rejected, then no replacement command is added to
  the undo history.

- **AC-17.27** Given a confirmed replacement, then the event
  retains its original ID and planning constraints and
  remains SCHEDULED.

- **AC-17.28** Given the completed CR-02 implementation,
  when the existing P1, P2 and CR-01 regression tests run,
  then all existing tests continue to pass.


### AC-18 View rescheduling history (UC-18)

User story: As the organizer, I want to review previous
reservations and attendance responses so that I can understand
how an event's plan has changed over time.

- **AC-18.1** Given an event that has never been rescheduled,
  when its history is viewed, then the system reports that
  no rescheduling history exists.

- **AC-18.2** Given a confirmed replacement, when its history
  is viewed, then the previous room, date, time and every
  original attendance response are retained.

- **AC-18.3** Given an event that has been rescheduled multiple
  times, when its history is viewed, then all previous
  reservations are retained in chronological order.

- **AC-18.4** Given an event with rescheduling history, when
  its current attendance responses change, then its
  historical responses remain unchanged.

- **AC-18.5** Given an event with rescheduling history, when
  the organizer views that history, then no event or saved
  data changes. Historical records are read-only.

- **AC-18.6** Given an event with rescheduling history,
  when the event is cancelled, then its previous
  rescheduling history remains available.

- **AC-18.7** Given a confirmed room-only replacement,
  when CampusPlan restarts, then the replacement reservation,
  preserved responses and historical responses remain intact.

- **AC-18.8** Given a confirmed date or time replacement,
  when CampusPlan restarts, then the replacement reservation,
  PENDING responses and historical responses remain intact.

- **AC-18.9** Given multiple historical reservations and
  room closures, when CampusPlan restarts, then the
  historical records and closures remain intact.

- **AC-18.10** Given the retained P2 data file, when it is
  loaded and an event is rescheduled, then its history
  is saved in format version 3 and the original migration
  backup remains byte-for-byte identical to the P2 file.

- **AC-18.11** Given a data file containing invalid
  rescheduling history, when CampusPlan loads it, then
  the error is reported and the original file is unchanged.

- **AC-18.12** Given an event with existing rescheduling
  history, when its latest replacement is undone, then
  earlier history entries remain intact.

## 9. CR-02 persistence approach

CR-02 extends format version 3 introduced by CR-01.
No additional data format version or migration process
is required.

1. **Store history within each event.** Each event contains
   a list of previous reservations. Every history entry
   contains the previous room ID, date, start and end
   times, and attendance responses.

2. **Preserve existing data.** P1 and P2 files load with
   empty rescheduling history. Existing IDs, reservations
   and attendance responses remain unchanged.

3. **Validate historical records.** Historical room IDs
   must reference existing rooms. Historical intervals
   must satisfy the existing interval rules, and historical
   responses must correspond to the event's invitees.

4. **Keep historical records immutable.** History entries
   and their response maps cannot be modified directly.
   Changes to current attendance responses do not affect
   historical responses.

5. **Save replacements atomically.** The replacement
   reservation, updated responses and previous plan are
   saved together as a single event record through the
   existing repository and persistence mechanism.

6. **Reuse the existing migration backup.** Before the
   first migrated save, the original P2 file is backed up
   using the migration process introduced in CR-01.

7. **Handle storage failures.** If saving a replacement
   fails, the original in-memory event and saved file
   remain unchanged. The failed operation is not added
   to the command history.

8. **Restore data after restart.** Current reservations,
   attendance responses, room closures and rescheduling
   history are restored when the application reopens
   the saved file.

9. **Retain historical plans independently of current
   constraints.** Historical reservations are not treated
   as active bookings. Current availability and room
   closures do not invalidate historical records.

The version 3 event history contains entries such as:

```json
{
  "id": "E001",
  "history": [
    {
      "roomId": "R01",
      "slot": {
        "date": "2026-11-02",
        "start": "13:00",
        "end": "15:00"
      },
      "responses": {
        "S001": "ACCEPTED",
        "S002": "ACCEPTED",
        "S003": "DECLINED",
        "S004": "PENDING",
        "S005": "PENDING",
        "S006": "PENDING"
      }
    }
  ]
}
```

Only the event ID and history fields are shown.
All other event fields remain part of the saved record.

### 9.1 Migration and persistence evidence

Manual acceptance testing was performed on a copy of
`sample-data/campusplan-p2.json` on 2026-12-08.

- E001 was loaded with its original reservation and responses.
- A room closure was added to its original reservation.
- A replacement preview was discarded without changing data.
- A replacement was confirmed and all responses became PENDING.
- Undo restored the original reservation, responses and flag.
- Redo restored the replacement and its history.
- Restarting CampusPlan preserved the replacement,
  current responses, historical responses and closure.
- The saved data file reported format version 3.
- The original P2 sample and migration backup had
  identical SHA256 hashes.

SHA256:

`64E6A9E72EB66B7E0BC1615C4E63ADBE5F3446A6B184C06348F1F23784B21FC6`

Nine additional persistence tests cover replacement
persistence, migration, malformed history and failed saves.

## 10. CR-02 decision record

### ADR-007: Immutable event history and atomic replacement confirmation

| | |
|---|---|
| **Status** | Accepted (P3, CR-02). |
| **Context** | CR-02 requires replacement suggestions for scheduled events, a preview of the consequences, confirmation with revalidation, preservation of previous plans and responses, and complete undo and redo. Existing scheduling constraints and persistence guarantees must remain intact. |
| **Alternatives** | 1. Cancel the original event and create a new event. This would complicate event identity, attendance responses and history. 2. Store previous reservations in a separate history repository. This would require coordinating multiple record changes during confirmation, persistence and undo. 3. Modify the existing event directly before confirmation. This would introduce the risk of partially applied changes when a preview is discarded or confirmation fails. 4. Extend the immutable Event record with rescheduling history and replace the complete record only after successful confirmation (chosen). |
| **Decision** | Store previous reservations and responses in immutable `ReschedulingHistoryEntry` records within `Event`. Reuse the existing scheduling rules with a snapshot that excludes only the event being rescheduled. Use an immutable `ReplacementPreview` to represent the original event, proposed reservation and consequences. Revalidate the proposal and preview before confirmation. Apply the complete replacement through the existing `SaveRecordCommand` and `CommandHistory`. Persist history within the existing version 3 JSON event record. |
| **Consequences** | The event retains its original identity and planning constraints. Previewing a replacement does not modify stored data. A room-only change preserves attendance responses, while a date or time change resets them. Undo and redo restore the entire event, including its history, in one operation. Existing Repository, Strategy and Command patterns are reused. History increases the size of the event record as replacements accumulate. A changed preview must be reviewed again, even if the replacement still satisfies minimum scheduling requirements. The undo and redo command stack remains session-based, while rescheduling history survives restart. |
| **Validation evidence** | 75 new automated tests: `EventReschedulingTest` (11), `ReplacementSuggestionTest` (14), `ReplacementPreviewTest` (25), `ReschedulingPersistenceTest` (9) and `CampusPlanCliReschedulingAcceptanceTest` (16). All 554 tests passed on `feat/CR-02` on 2026-12-08, with zero failures, errors or skipped tests in the final run. All 13 manual verification steps passed using a copy of the retained P2 dataset. The migrated file was saved in format version 3, and the migration backup matched the original P2 file byte for byte. |

### 10.1 Implementation evidence

| Contribution | Commit |
|---|---|
| Rescheduling domain model and history | `e64d25f` |
| Replacement suggestions and scheduling constraints | `d7d561e` |
| Replacement preview, confirmation and undo-redo | `9ac2663` |
| History persistence, migration and atomic saves | `e9f5ab6` |
| CLI integration and acceptance tests | `584eabc` |

All implementation commits relate to issue #15 (CR-02 / FR-10).