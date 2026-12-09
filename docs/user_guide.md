# CampusPlan User Guide

CampusPlan helps a student society organizer plan study sessions, project meetings, workshops and gaming nights. You record which students are free, ask CampusPlan for the best room and time, book one, record who is coming, and recover when a room closes. Everything runs on one computer from a text menu, and everything is saved to one file after every change.

This guide is for the organizer. It covers installing and starting CampusPlan, every menu option, and what to do when something goes wrong. The examples are real output from release P3, using the bundled sample data.

## 1. Before you start

| You need | How to check |
|---|---|
| JDK 21 or newer | `java -version` shows 21 or higher. `JAVA_HOME` must point at that JDK. |
| Internet the first time only | The Maven Wrapper downloads Maven and the libraries on the first build. After that CampusPlan works offline. |

You do not need to install Maven. Open a terminal in the project folder (the one with `pom.xml`). On Windows use `mvnw.cmd` instead of `./mvnw` in every command below.

| To | Run |
|---|---|
| Start CampusPlan | `./mvnw -q compile exec:java` |
| Start with a different data file | `./mvnw -q compile exec:java -Dexec.args="path/to/file.json"` |
| Run all automated tests | `./mvnw test` |
| Build and test with coverage | `./mvnw verify` |

## 2. Starting CampusPlan

CampusPlan prints the data file it is using, then the main menu:

```
Data file: C:\...\data\campusplan.json
```

The default data file is `data/campusplan.json` in the folder you start from.

**First start.** If the data file does not exist, CampusPlan says `No saved data found.` and offers:

1. **Sample data where a meeting can be scheduled**: 7 rooms, 12 students, a week of availability (2 to 8 November 2026) and 3 draft events.
2. **Sample data where no meeting can be scheduled**: the same, except event E001 needs all six invitees and one of them is never free.
3. **Start with no data** (also chosen by pressing Enter).

Sample data can only be loaded into an empty application, and loading it cannot be undone.

**Answering prompts.** Type the answer and press Enter. Dates are `YYYY-MM-DD`. Times are `HH:MM` on the hour or half hour, between 08:00 and 22:00. IDs look like `S001` (students), `R01` (rooms) and `E001` (events).

**When something is wrong** CampusPlan prints one line starting with `Error:` and shows the menu again. A rejected action never changes your data. For example:

```
Error: Email amira.castell@campusplan.example is already used by another student.
Error: Times must be on a 30-minute boundary, such as 09:00 or 09:30.
```

## 3. The main menu

```
CampusPlan
  1. Add student                    14. Suggest times for event
  2. Edit student                   15. Schedule event from a suggestion
  3. View student                   16. Cancel scheduled event
  4. Search students                17. Record attendance response
  5. List rooms                     18. Export event roster
  6. Filter rooms                   19. Undo last change
  7. Add availability               20. Redo last undone change
  8. Remove availability            21. Add room closure
  9. View availability              22. Remove room closure
 10. Create draft event             23. List room closures
 11. Edit draft event               24. Reschedule event
 12. View event                     25. View rescheduling history
 13. List events                     0. Quit
```

(CampusPlan prints the menu in one column; it is shown in two here to save space.)

## 4. Students (options 1 to 4)

| Option | What you enter | What happens |
|---|---|---|
| **1 Add student** | Name, email | Creates the student with the next ID, for example `Created S013  Zara Quill <zara.quill@campusplan.example>`. The name must be 1 to 100 characters. The email must have exactly one `@`, text on both sides and no spaces, and must not belong to another student (capital letters and surrounding spaces are ignored when comparing). |
| **2 Edit student** | Student ID, then a new name and email | The current value is shown in brackets. Leave an answer blank to keep it. The ID never changes. |
| **3 View student** | Student ID | Shows the name, email and availability by date. |
| **4 Search students** | Part of a name or email | Lists every match, ignoring case. A blank search lists everyone. |

Students cannot be deleted.

## 5. Rooms (options 5 and 6)

| Option | What you enter | What happens |
|---|---|---|
| **5 List rooms** | Nothing | Lists every room with its capacity and features. |
| **6 Filter rooms** | Minimum capacity (blank for any), required features (blank for none) | Lists only rooms with at least that many seats and every listed feature. Features are `WHITEBOARD`, `PROJECTOR` and `ACCESSIBLE`, separated by commas. |

Example, minimum 6 seats with a whiteboard:

```
ID    Name                           Capacity  Features
R01   Maple Hall 101                        6  WHITEBOARD
R02   Maple Hall 204                       12  WHITEBOARD, PROJECTOR, ACCESSIBLE
R04   Birch Study Room B                    8  WHITEBOARD, ACCESSIBLE
R06   Aspen Seminar Room                   20  WHITEBOARD, PROJECTOR
```

Rooms cannot be edited in CampusPlan.

## 6. Availability (options 7 to 9)

A student is only counted as able to attend if one of their availability intervals covers the whole event. No availability means not available.

| Option | What you enter | What happens |
|---|---|---|
| **7 Add availability** | Student ID, date, start, end | Adds the interval. Overlapping or touching intervals on the same day are merged into one. |
| **8 Remove availability** | Student ID, date, start, end | Removes that time. If the student has ACCEPTED a scheduled event during it, the removal is refused and the event is named: change their response or cancel the event first. |
| **9 View availability** | Student ID | Lists the student's intervals by date. |

Intervals are half-open: 13:00-14:00 and 14:00-15:00 do not overlap.

## 7. Events (options 10 to 13)

| Option | What you enter | What happens |
|---|---|---|
| **10 Create draft event** | Title, invitee IDs (comma-separated), first day, last day (blank for the same day), duration in minutes, required features, minimum attendance | Creates a DRAFT event. Rules: 2 to 20 different invitees, a window of 1 to 7 days, 30 to 180 minutes in steps of 30, and a minimum attendance from 2 to the number of invitees. Every invitee starts PENDING. |
| **11 Edit draft event** | Event ID, then each field | Only drafts can be edited. Leave an answer blank to keep it, or type `NONE` to clear the required features. |
| **12 View event** | Event ID | Shows the details. A scheduled event also shows its room and time, how many invitees are eligible, response totals and each invitee's response, and a `Needs replan:` line if its room is closed during its time. |
| **13 List events** | Date and status filters (blank for all) | Lists events. Scheduled events are matched on their booked date; drafts and cancelled events on their date window. |

Example of option 12 on a scheduled event:

```
ID:                 E001
Title:              Capstone project meeting
Status:             SCHEDULED
Room and time:      R01 Maple Hall 101, 2026-11-02 13:00-15:00
Date window:        2026-11-02 to 2026-11-04 (3 days)
Duration:           120 minutes
Required features:  WHITEBOARD
Minimum attendance: 4 of 6
Eligible participants: 5 of 6
Accepted: 2
Pending:  3
Declined: 1
```

Eligible participants (who *could* come) and responses (who *said* they will come) are separate on purpose.

## 8. Planning an event (options 14 to 16)

**14 Suggest times for event.** Enter a draft event's ID. CampusPlan tries every room and every half-hour start in the event's date window and shows the top five. The best options have the most eligible invitees, then the earliest time, then the room with the fewest spare seats. Each one explains who can come and why the others cannot:

```
Top suggestions for E001 Capstone project meeting (nothing is reserved until an event is scheduled):
1. R01 Maple Hall 101  2026-11-02 13:00-15:00  5 of 6 eligible
   Eligible: S001 Amira Castell, S002 Jonah Whitfield, S003 Priya Ramanathan, S004 Tomas Okafor, S005 Lena Brightwater
   Not eligible:
     S006 Mateo Silvan: not available 13:00-15:00
```

A room is only suggested if it seats every invitee, has every required feature, is not booked and is not closed. If nothing qualifies, CampusPlan says so and shows how many options failed because of the room and how many because too few people could attend. Nothing is booked by this option.

**15 Schedule event from a suggestion.** Enter the event ID. The same list is shown; type the number of the one you want, or leave it blank to keep the draft. CampusPlan checks the choice again before booking it, so if the room has since been booked or closed, or too few people can still come, you get an `Error:` and nothing changes. Scheduling books the room but does not accept anyone on their behalf.

**16 Cancel scheduled event.** Enter the event ID. CampusPlan shows the event and asks you to type `YES`. Anything else leaves it unchanged (`Not cancelled; nothing changed.`). A cancelled event keeps its responses and history, frees its room, and cannot be scheduled again.

## 9. Attendance responses (option 17)

Enter the event ID, the student ID and the response: `PENDING`, `ACCEPTED` or `DECLINED`.

- **ACCEPTED** is only allowed if the student is available for the whole event, has not accepted another scheduled event at an overlapping time, and the event's room is not closed during it. Otherwise you get an error that gives the reason, for example `Error: Cannot accept event E001: not available 13:00-15:00.`
- **PENDING** and **DECLINED** are always allowed and release the student's time.

## 10. Exporting a roster (option 18)

Enter the event ID and a file name, for example `roster.csv`. CampusPlan writes a UTF-8 CSV file:

```
student_id,name,email,response
S001,Amira Castell,amira.castell@campusplan.example,ACCEPTED
S002,Jonah Whitfield,jonah.whitfield@campusplan.example,PENDING
```

Commas, quotes and line breaks in names are quoted correctly, so the file opens cleanly in a spreadsheet. The folder must already exist, an existing file is never overwritten, and exporting does not change your data. A relative name is saved in the folder you started CampusPlan from.

## 11. Undo and redo (options 19 and 20)

**19 Undo last change** reverses the most recent change and says what it undid, for example `Undone: Reschedule event E001 Capstone project meeting in R04 on 2026-11-02 13:00-15:00`. **20 Redo last undone change** puts it back.

- Every change can be undone, newest first: students, availability, events, scheduling, cancelling, responses, closures and replacements. There is no limit on how many changes are kept during a session.
- Undoing a schedule returns the event to a draft and frees the room. Undoing a replacement restores the old room, time, responses and history together.
- Making a new change after an undo clears redo.
- Viewing, exporting, previews and rejected input are not changes and are not undone.
- The result of an undo is saved straight away. Undo history is cleared when you quit.

## 12. Room closures (options 21 to 23)

Use a closure when a room becomes unavailable after events have been arranged, for example for a repair.

**21 Add room closure.** Enter the room ID, date, start and end (same rules as availability). CampusPlan names every scheduled event in that room that overlaps:

```
Closed R01 Maple Hall 101 on 2026-11-02 14:00-16:00.
Needs replan: E001 Capstone project meeting (R01, 2026-11-02 13:00-15:00)
```

The same closure twice is refused. Overlapping closures of one room are both kept and together block all of their time.

**22 Remove room closure.** Enter the room ID and exactly the date and times the closure was added with (option 23 shows them). CampusPlan names any event that no longer needs a replan.

**23 List room closures.** Lists every closure with the events it affects:

```
R01 Maple Hall 101  2026-11-02 14:00-16:00
  Needs replan: E001 Capstone project meeting (R01, 2026-11-02 13:00-15:00)
```

**What a closure does.** While a room is closed it is never suggested or booked for an overlapping time, and nobody can accept an event booked there at that time. Nothing already arranged changes. The affected event stays `SCHEDULED`, keeps its room and every response, and is shown as `SCHEDULED NEEDS_REPLAN` in the event list. The flag disappears as soon as the last overlapping closure is removed or the event is cancelled. To fix a flagged event, reschedule it (option 24) or cancel it (option 16).

## 13. Rescheduling an event (option 24)

Any scheduled event can be moved, flagged or not.

1. Choose **24** and enter the event ID.
2. CampusPlan shows the current reservation and up to five replacements. They use the event's original invitees, duration, features, minimum attendance and date window. The current room and time is left out, and the event's own booking does not count against it, but every other booking, commitment and closure applies.
3. Type the number of a replacement, or leave it blank to change nothing.
4. Read the preview:

```
Replacement preview for E001:
Current reservation: R01 Maple Hall 101, 2026-11-02 13:00-15:00
Proposed reservation: R04 Birch Study Room B, 2026-11-02 13:00-15:00
Eligible students: 5 of 6
  ...
Students losing eligibility:
  None
Room-only change: all attendance responses will be preserved.
Nothing changes until the replacement is confirmed.
```

5. Type `YES` to confirm. Anything else prints `Replacement discarded; nothing changed.`

| If the replacement | Then |
|---|---|
| Only changes the room | Every response is kept. |
| Changes the date or time | Every response becomes PENDING, and the preview lists them. Contact the invitees and record their new responses (option 17). |
| Is discarded, or no longer valid when you confirm | Nothing changes. Run option 24 again for a fresh preview. |

If no replacement qualifies, CampusPlan explains why and leaves the event as it is. You can keep it or cancel it.

The event keeps its ID and stays `SCHEDULED`. The old room, time and responses are saved in its rescheduling history. Undo (19) restores the whole previous plan; redo (20) applies the replacement again. A restored event can still be flagged if its old room is closed.

## 14. Rescheduling history (option 25)

Enter the event ID to see every earlier reservation and the responses it had, oldest first, then the current plan:

```
Rescheduling history for E001 Capstone project meeting:
Previous reservation 1:
  Room and time: R01 Maple Hall 101, 2026-11-02 13:00-15:00
  Attendance responses:
    S001  Amira Castell                  ACCEPTED
    S002  Jonah Whitfield                ACCEPTED
    S003  Priya Ramanathan               DECLINED
    ...
Current status: SCHEDULED
Current reservation: R04 Birch Study Room B, 2026-11-02 13:00-15:00
```

History is read-only. Old reservations do not hold rooms or anyone's time. History is kept after cancellation and restart.

## 15. Quitting (option 0)

Everything is already saved after every change, so you can quit at any time. When you start again, all students, availability, events, responses, closures and history are as you left them.

## 16. Your data file

- **Where it is.** `data/campusplan.json` in the folder you start from, or the path you pass when starting. The full path is printed at startup.
- **Back up.** With CampusPlan closed, copy the file somewhere else.
- **Restore.** With CampusPlan closed, copy the backup over the data file and start again. The file is fully checked on load.
- **Reset.** With CampusPlan closed, delete or rename the data file. The next start offers the sample data again.
- **Opening a file from an older release (P1 or P2).** It opens without any edits. On your first change, CampusPlan copies the original to `<file>.v1-backup` or `<file>.v2-backup` and then saves in the new format. An existing backup is never replaced. If the backup cannot be made, nothing is saved. To try this with the retained P2 file, copy `sample-data/campusplan-p2.json` and start CampusPlan with the copy as its data file.
- **Damaged file.** If the file is not valid JSON, breaks a rule or comes from a newer release, CampusPlan shows an `Error:` naming the problem and offers to (1) quit and leave the file unchanged, the default, or (2) after you type `YES`, rename it to `campusplan.json.corrupt-<date>-<time>` and start empty. The file's contents are never changed.
- **Failed save.** If a save fails, for example because the folder is read-only, the change is not applied and the previous file is kept.

## 17. Troubleshooting

| Problem | What to do |
|---|---|
| The build says the Java version is wrong | Install JDK 21 and point `JAVA_HOME` at it, then open a new terminal. |
| `java -jar` on the packaged jar fails | Start with `./mvnw -q compile exec:java` instead. The jar does not bundle its libraries. |
| Names with accents or other scripts show as `?` on Windows | Run `chcp 65001` before starting. The data itself is stored correctly. |
| A time is refused | Use `HH:MM` on the hour or half hour, between 08:00 and 22:00, with start before end. |
| An acceptance is refused | Read the reason. The student is not free for the whole event, has accepted something overlapping, or the room is closed. |
| Confirming a replacement is refused | Something changed since the preview. Run option 24 again. |
| A closure cannot be removed | Enter exactly the room, date and times shown by option 23. |

The full list of known limitations, with workarounds, is in `known_issues.csv`.
