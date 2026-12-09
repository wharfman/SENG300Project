# CampusPlan SENG 300 Project

CampusPlan is a menu-driven command-line application that helps a student society organizer plan study sessions, meetings and workshops. In release P1 the organizer can manage students, browse and filter the room catalogue, record each student's availability, and create and edit draft events. In release P2 the organizer can also get the top five rooms and times for a draft event, with who can and can't attend, schedule the event in one of them, and cancel a scheduled event. The organizer can record attendance responses, view eligible participant counts separately from attendance responses, filter events by date and status, view event details, export event rosters as CSV files, and undo and redo changes. In release P3 the organizer can record room closures, identify scheduled events that need replanning, preview and confirm replacement reservations, and view previous reservations and attendance responses in rescheduling history. Replacement plans preserve the original event identity and planning constraints. Data files from P1 and P2 open without edits and are backed up before they are first saved in the new format. All data is saved to a local JSON file after every successful change.

## Prerequisites

- **JDK 21 or newer.** Check with `java -version`. Maven uses `JAVA_HOME`, so it must point at the JDK 21 folder too (`echo $JAVA_HOME`, or `echo %JAVA_HOME%` in Windows Command Prompt). If you have several JDKs, set `JAVA_HOME` to the 21 one and open a new terminal.
- **No Maven install needed.** The Maven wrapper (`mvnw` / `mvnw.cmd`) downloads Maven 3.10.0 the first time it runs. It also downloads the dependencies (Jackson, JUnit 5, JaCoCo, and the exec plugin), so the first build needs internet access. After that everything works offline.

## Commands

Run these from the repository root. On Windows use `mvnw.cmd` instead of `./mvnw`.

| Task | Command |
|---|---|
| Build | `./mvnw compile` |
| Run all tests | `./mvnw test` |
| Run one test class | `./mvnw test -Dtest=RoomServiceTest` |
| Run one test method | `./mvnw test -Dtest=RoomServiceTest#filtersByCapacity` |
| Run the application | `./mvnw -q compile exec:java` |
| Run with a different data file | `./mvnw -q compile exec:java -Dexec.args="path/to/campusplan.json"` |
| HTML test report (`target/reports/surefire.html`) | `./mvnw clean test surefire-report:report-only` |
| Coverage report (`target/site/jacoco/index.html`) | `./mvnw test` (written automatically) |
| Package a jar into `target/` | `./mvnw package` |
| Remove build output | `./mvnw clean` |

The test and coverage reports for each release are copied to `docs/test-report/`.

## Using the application

The main menu:

| Option | Does |
|---|---|
| 1-4 | Add, edit, view and search students. Viewing a student also shows their availability by date. |
| 5-6 | List rooms, or filter by minimum capacity and required features. |
| 7-9 | Add, remove and view a student's availability. Dates are `YYYY-MM-DD`, times are `HH:MM` on the hour or half hour, between 08:00 and 22:00. Removing availability that conflicts with an accepted scheduled event is rejected. |
| 10-12 | Create, edit and view events. Only drafts can be edited. When editing, leave an answer blank to keep the current value, or type `NONE` to clear the required features. Viewing a scheduled event also shows its room, time and eligible participant count, and a `Needs replan:` line if its room is closed during its time. Attendance response totals and individual responses are shown separately. |
| 13 | List events with optional date and status filters. Leave either filter blank to include all values. Scheduled events are filtered by their scheduled date; draft and cancelled events are filtered by their date window. A scheduled event whose room is closed during its time is shown as `SCHEDULED NEEDS_REPLAN`, and is still included when filtering by `SCHEDULED`. |
| 14 | Suggest times for a draft event. Shows the top five room and time options (most people able to attend first, then earliest, then the closest-fitting room), with who can attend and why the others can't. If nothing works, it shows how many options failed because of the room and how many because too few people could come. Nothing is booked. |
| 15 | Schedule a draft event. Shows the same list as option 14, then you pick one by number (blank keeps it as a draft). The choice is checked again before it is saved, so if the room has been booked or closed, or too few people can come any more, you get an `Error:` and nothing changes. Scheduling books the room; nobody's response changes. |
| 16 | Cancel a scheduled event. It shows the event and asks you to type `YES`; anything else leaves it as it was. A cancelled event keeps its responses, frees its room, and can't be scheduled again. |
| 17 | Record an invitee's attendance response for a scheduled event (PENDING, ACCEPTED or DECLINED). Accepting requires the event's room to be open for its whole time, full availability and no overlapping accepted event. Changing a response to PENDING or DECLINED releases the attendance commitment. |
| 18 | Export an event roster as a UTF-8 CSV file. Enter the event ID and destination filename. Includes student IDs, names, emails and attendance responses. Existing files are not overwritten. |
| 19-20 | Undo the last change, or redo the last undone change. Every successful change made in this session can be undone, newest first (adding or editing students, availability and events, scheduling and cancelling, recording responses, adding or removing room closures, and confirming replacement plans). Undoing initial scheduling restores the draft and frees the room. Undoing a replacement restores the previous reservation, attendance responses and rescheduling history. Making a new change after an undo clears redo. Exports, viewing, previews and rejected input are not changes. The result is saved straight away. |
| 21-23 | Add, remove and list room closures. See [Room closures](#room-closures) below. |
| 24 | Reschedule a scheduled event. Shows replacement suggestions using the original planning constraints, previews the selected replacement and requires `YES` before confirmation. |
| 25 | View rescheduling history. Shows previous reservations and attendance responses in chronological order, followed by the current event status and reservation when applicable. Nothing is changed. |
| 0 | Quit. Everything is already saved. |

Errors are printed as one `Error:` line and the menu is shown again; a rejected action never changes saved data.

### Room closures

A closure records that a room can't be used at a certain time, for example because of a repair. It uses the same date and time rules as availability.

- **Add (21).** Enter the room ID, date, start and end. The same closure twice is rejected. Overlapping closures of one room are both kept, and together they block all of their time. CampusPlan then lists every scheduled event in that room whose time overlaps the closure as `Needs replan`.
- **Remove (22).** Enter the room ID and exactly the date and times the closure was added with. Other closures stay, even overlapping ones. CampusPlan lists any event that no longer needs a replan.
- **List (23).** Every closure by room, date and time, with the events it affects.

While a room is closed, it is not suggested or scheduled for any time that overlaps the closure, and nobody can accept an event booked there at that time. Nothing already arranged changes: the event stays `SCHEDULED` and keeps its room and every response, and its accepted invitees can't accept anything else at that time. The `NEEDS_REPLAN` flag is worked out from the current closures each time, so removing the last overlapping closure or cancelling the event clears it straight away. Adding and removing closures can be undone.

An organizer can resolve a flagged event by confirming a replacement reservation through option 24. The original reservation and attendance responses remain recorded until the replacement is successfully confirmed.

### Rescheduling events

Any SCHEDULED event can be rescheduled, including events flagged NEEDS_REPLAN.

1. Select option 24.
2. Enter the event ID, for example `E001`.
3. Review the current reservation and available replacement suggestions.
4. Select a replacement by number, or leave the selection blank to return without changing anything.
5. Review the replacement preview, including the old and proposed room and time, eligible students, students losing eligibility and attendance responses that would reset.
6. Type `YES` to confirm. Any other response discards the preview without changing the event.

Replacement suggestions use the event's original invitees, duration, required room features, minimum attendance and date window. The current room and time combination is excluded. Only the event's own reservation and accepted commitments are ignored when evaluating alternatives. All other conflicts and room closures still apply.

If no replacement qualifies, CampusPlan explains why and leaves the original event unchanged. The organizer can keep the event or cancel it through option 16.

Attendance responses are handled as follows:

| Replacement type | Result |
|---|---|
| Room-only change | All attendance responses are preserved. |
| Date or time change | Every attendance response becomes PENDING. |
| Discarded preview | Nothing changes. |
| Failed confirmation | Nothing changes. |

Confirmation checks the replacement again using current data. If the original event or the proposed replacement consequences have changed, the organizer must obtain a new preview.

A successful replacement keeps the original event ID, planning details and SCHEDULED status. The previous reservation and all previous attendance responses are saved in rescheduling history.

### Viewing rescheduling history

1. Select option 25.
2. Enter the event ID.
3. Review the previous reservations and their attendance responses.

History entries are displayed in chronological order and cannot be edited. Previous reservations do not occupy rooms or create attendance commitments.

Rescheduling history remains available after subsequent replacements, cancellation and application restart.

Option 19 undoes a confirmed replacement, restoring the complete previous event. Option 20 redoes the replacement. An event restored by undo may still be flagged NEEDS_REPLAN if its original room is closed.

### Exporting an event roster

1. Select option 18.
2. Enter the event ID, for example `E002`.
3. Enter a destination filename, for example `roster.csv`.

The CSV contains the columns `student_id,name,email,response` and
includes all invited students and their current attendance responses.
Commas, quotation marks and line breaks are escaped correctly.

Relative paths are resolved from the application's working directory.
The destination directory must already exist. Exporting a roster does
not modify saved application data. Existing files are not overwritten.

## Data files

| Data | Location | Persistence |
|---|---|---|
| Students, availability, room closures, events and rooms | `data/campusplan.json` (relative to the folder you run from), or the path given as the first program argument | Saved as UTF-8 JSON after every change. The full path is printed at startup. |
| Built-in room catalogue | [src/main/resources/seed/rooms.json](src/main/resources/seed/rooms.json) | Read-only. Copied into the data file the first time something is saved. |
| Sample datasets | [sample-data/](sample-data/) (also bundled in `src/main/resources/seed/`) | Read-only. Offered on first start. |

The `data/` folder is in `.gitignore`, so personal data is never committed.

The data file holds a `formatVersion` number (currently `3`) and one list each of rooms, students, availability, room closures and events. A scheduled event also has a `roomId` and a `slot` (date, start and end), and every event has a rescheduling `history` list. Version 1 and 2 files from P1 and P2 still load without edits, with no closures and empty history. Before the first save over one of them, the original is copied to `campusplan.json.v1-backup` or `campusplan.json.v2-backup` (an existing backup is never replaced), and the file is then saved as version 3. If the backup can't be made, nothing is saved. Dates are stored as `YYYY-MM-DD` and times as `HH:MM`, with no time zone. Saving writes a temporary file and then replaces the data file, so the file is never left half-written.

Each successful replacement appends the previous room ID, reservation interval and all previous attendance responses to the event's `history` list. Current reservations, current responses, room closures and rescheduling history survive restart. The undo and redo command stacks themselves are not persisted.

## Seed data

When CampusPlan starts and there is no data file, it says so and offers:

1. **Sample data where a meeting can be scheduled.** `sample-data/campusplan-sample.json`: the 7 catalogue rooms, 12 fictional students, availability on every day from 2 to 8 November 2026, and 3 draft events. In E001 "Capstone project meeting", five of the six invitees are free on Monday 2 November 13:00-16:00 and four rooms seat six with a whiteboard, so the minimum attendance of 4 can be met.
2. **Sample data where no meeting can be scheduled.** `sample-data/campusplan-no-suggestion.json`: identical, except E001 needs all six invitees. S006 is never free in its window, so no room and time qualifies.
3. **Start with no data.** Nothing is written until the first change. Pressing Enter also chooses this.

`sample-data/campusplan-p2.json` is not offered at startup. It is a data file saved by the P2 release (format version 2), kept unchanged so P3 can test that it still loads. Opening a copy upgrades the copy to version 3 on its first change, after backing it up as `<copy>.v2-backup`. It was made from the first sample by scheduling E001, E002 and E003, recording responses on E001, cancelling E002 and creating draft E004. To open it, copy it and pass the copy as the data file: `./mvnw -q compile exec:java -Dexec.args="path/to/copy.json"`.

Seed data can only be loaded into an empty application. It is never offered again once data exists. To load it again, reset as described below.

Every room in a catalogue or data file must satisfy these rules:

- `id`: required, and unique.
- `name`: 1-60 characters after trimming, and unique ignoring case.
- `capacity`: a number from 1 to 100.
- `features`: zero or more of `WHITEBOARD`, `PROJECTOR`, `ACCESSIBLE`.

If the built-in catalogue is missing or breaks a rule, the app prints an `Error: Room catalogue ...` message and exits with status 1.

## Reset and backup

CampusPlan stores its application data in one JSON file, so backing up and resetting is done with ordinary file operations while the app is closed.

- **Back up:** copy `data/campusplan.json` somewhere else, for example `cp data/campusplan.json backup-2026-11-02.json` (`copy` in Windows Command Prompt).
- **Restore a backup:** close CampusPlan, copy the backup over `data/campusplan.json`, and start again. The file is fully checked when it loads.
- **Reset to empty or to sample data:** close CampusPlan, then delete or rename `data/campusplan.json`. The next start offers the sample datasets or an empty start.
- **Use a separate file**, for example for a demo, without touching your data: pass its path, as in `./mvnw -q compile exec:java -Dexec.args="demo/campusplan.json"`.

If the data file is damaged (not valid JSON, a broken rule, or a newer format version), CampusPlan shows an `Error:` line naming the file and, for broken JSON, the line and column. It then offers:

1. **Quit and leave the file unchanged** (the default).
2. **Set the file aside and start with no data.** After you type `YES`, the file is renamed to `campusplan.json.corrupt-<date>-<time>` with its contents unchanged, so it can be repaired and restored later.

If a save fails, for example because the folder is read-only, the change is not applied and the previous file is kept.

## Known limitations

The full list, with severity, workaround and status for each item, is in [docs/known_issues.csv](docs/known_issues.csv). Step-by-step instructions for every menu option are in [docs/user_guide.pdf](docs/user_guide.pdf).

- **Replacement planning constraints.** Rescheduling retains the original invitees, duration, required features, minimum attendance and date window. These planning details cannot be edited for a scheduled event.
- **Replacement preview validity.** If the original event or proposed replacement consequences change before confirmation, a new preview is required.
- **No real notifications.** Attendance responses are reset when a replacement changes the date or time, but no emails or other notifications are sent.
- **Undo history lasts one session.** Closing CampusPlan clears it, although every undo is already saved. Loading sample data at startup can't be undone.
- **A cancelled event releases its current reservation.** Only scheduled events retain an active room and time. Previously recorded rescheduling history remains available for cancelled events.
- **Rooms are read-only** from the app. They can only be changed by editing the JSON files.
- **Closures can't be edited.** Remove the closure and add the corrected one.
- **No way to delete students or events.** Physical deletion is out of scope in the brief.
- **Non-ASCII text on Windows.** Data is always stored correctly as UTF-8, but the Windows console may show characters such as `李` as `?`, and typing them may not work, unless the console uses UTF-8 (run `chcp 65001` first).
- **One user at a time.** Running two copies on the same data file at once is not supported; the last save wins.
- **`./mvnw package` builds a plain jar** with no bundled dependencies, so `java -jar` doesn't work. Use the `exec:java` command above.

## Component layout

CampusPlan uses a layered architecture. Each layer is a package under `com.campusplan` in `src/main/java`, and `Main` wires them together at startup. See `docs/design.md` for the class diagram, interface contracts and decisions.

| Layer | Package | Responsibility | Key classes |
|---|---|---|---|
| UI | `ui` | Menu-driven command-line interface | `CampusPlanCli`, `CorruptDataPrompt` |
| Application | `application` | Use cases and rules that span many records, such as ID assignment, unique emails, invitees existing, protection of accepted attendance commitments when removing availability, and room closures | `StudentService`, `RoomService`, `AvailabilityService`, `EventService`, `SeedLoader`, `RosterExportService`, `ClosureService` |
| Application | `application.command` | Undo and redo of every change (Command pattern) | `Command`, `CommandHistory`, `SaveRecordCommand` |
| Application | `application.scheduling` | Scheduling and replacement suggestions, replacement preview and confirmation, attendance response validation, participant eligibility, NEEDS_REPLAN flag, scheduling rules (Strategy pattern) and ranking | `SchedulingService`, `Suggestion`, `SuggestionResult`, `ReplacementPreview`, `Schedule`, `RoomRule`, `InviteeRule` and the six rule classes |
| Domain | `domain` | Immutable records that enforce their own rules, including event reservations and rescheduling history | `Student`, `Room`, `AvailabilityInterval`, `Availability`, `RoomClosures`, `EventDetails`, `Event`, `ReschedulingHistoryEntry`, `ValidationException` |
| Persistence | `persistence` | Storage interfaces and their implementations | `StudentRepository`, `RoomRepository`, `AvailabilityRepository`, `EventRepository`, `ClosureRepository`, the `InMemory*` test repositories, `JsonDataStore`, `JsonRoomRepository`, `StorageException` |

Dependencies between layers:

- `ui` uses `application` and `domain`.
- `application` uses `persistence` and `domain`.
- `persistence` uses `domain`.
- `domain` depends on no other layer.
- Only `Main` references every layer.

Repository layout:

```
src/main/java/       Application source, by layer
src/main/resources/  Built-in room catalogue and bundled sample datasets (seed/)
src/test/java/       Tests, same package structure as src/main/java
sample-data/         Sample datasets (one where a meeting can be scheduled, one where none can) and the retained P2 file
docs/                Requirements, design, plan, pattern catalogue, changelog, traceability.csv, test-report/, release.txt,
                     user guide, change-impact report, known_issues.csv, final retrospective
data/                Created at runtime for the data file (not committed)
pom.xml              Maven build file
```
