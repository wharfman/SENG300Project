# CampusPlan Requirements: FR-04 to FR-08 (P2)

This document continues `requirements.pdf`, which covers FR-01 to FR-03 (UC-01 to UC-07, AC-01 to AC-07 and the team NFRs). It uses the same layout: each use case has a summary table, a main flow, alternate flows and exceptions, followed by acceptance criteria. The P2 acceptance criteria are written as Given/When/Then scenarios, including the error paths.

The examples use the seed room catalogue (R01-R07) and the sample dataset where a meeting can be scheduled (`sample-data/campusplan-sample.json`), unless a criterion sets up its own data. Every `Error:` message is shown exactly as CampusPlan prints it. The JUnit tests for each feature are listed under its FR in `traceability.csv`.

## Use Cases

### UC-08 Get explained scheduling suggestions

| Item | Details |
|---|---|
| Requirement | FR-04 |
| Goal | See the best rooms and times for a draft event, and why each invitee can or can't attend, without reserving anything. |
| Trigger | The organizer chooses 14 (Show suggestions). |
| Success end condition | Up to five suggestions are shown in ranked order, each with its eligible invitees and the reason for every other invitee. Nothing is stored. |
| Failure end condition | Nothing changes, since this use case only reads data. |

Main flow:

1. The organizer chooses 14 and enters the event ID (E001) at `Event ID:`.
2. The system takes every catalogue room and every start on a 30-minute boundary in the event's date window, from 08:00 up to the last start that still ends by 22:00.
3. For each candidate, the system checks the room rules in order: the room seats every invitee, has every required feature, and has no SCHEDULED event overlapping that time. The first failure rejects the candidate for its room.
4. For a candidate whose room passes, the system checks each invitee: they must be available for the whole time and must not have ACCEPTED another SCHEDULED event that overlaps it. Times are half-open, so 13:00-14:00 and 14:00-15:00 don't overlap.
5. Candidates with at least the minimum attendance are ranked by most eligible invitees, then earliest date and time, then fewest unused seats (capacity minus invitees), then room ID.
6. The system prints the top five, for example `1. R01 Maple Hall 101  2026-11-02 13:00-15:00  5 of 6 eligible`, then `Eligible:` with each eligible invitee's ID and name, and `Not eligible:` with each other invitee's reason, for example `S006 Mateo Silvan: not available 13:00-15:00`.

Alternate flows:

- 5a. Fewer than five candidates qualify. All of them are shown.
- 5b. No candidate qualifies. The system prints `No suggestions: no room and time can host E001 Capstone project meeting.`, then the number of candidates rejected for the room and the number rejected for attendance, on separate lines.
- 6a. Every invitee is eligible. The system prints `Not eligible: none`.
- 6b. An invitee fails both invitee rules. Both reasons are shown, separated by `; `.

Exceptions (each prints an `Error:` line, and nothing changes):

- 1a. The event doesn't exist: `Error: No event with ID E404.`
- 1b. The event isn't a draft: `Error: Only DRAFT events can get suggestions; event E001 is SCHEDULED.`

### UC-09 Schedule an event from a suggestion

| Item | Details |
|---|---|
| Requirement | FR-05 |
| Goal | Turn a suggestion into a confirmed event with a reserved room, without ever booking something that has stopped being valid. |
| Trigger | The organizer chooses 15 (Schedule event). |
| Success end condition | The event is SCHEDULED with the chosen room and time, which no other event can then use. All responses stay PENDING. |
| Failure end condition | The event and every other record are left exactly as they were. |

Main flow:

1. The organizer chooses 15 and enters the event ID.
2. The system shows the suggestions as in UC-08, numbered 1 to 5.
3. At `Suggestion to schedule (1-5, blank to leave it as a draft):` the organizer enters 1.
4. The system checks the chosen room and time again against the current data, using the same rules as UC-08.
5. The system saves the event as SCHEDULED with that room and time and prints `Scheduled E001 Capstone project meeting in R01 Maple Hall 101, 2026-11-02 13:00-15:00.`

Alternate flows:

- 2a. There are no suggestions. The system shows the UC-08 no-result message and nothing is asked.
- 3a. The organizer leaves the answer blank. The system prints `Nothing scheduled; E001 is still a draft.`
- A1. Viewing a scheduled event (option 12) shows `Room and time:` with the booking.

Exceptions (each prints an `Error:` line, and nothing changes):

- 1a. The event doesn't exist, or isn't a draft (UC-08 1a and 1b). A cancelled event gives `Error: Event E002 is CANCELLED and cannot be scheduled again.` when it is confirmed.
- 3b. The answer isn't a number from the list: `Error: Suggestion number must be 1-5.`
- 4a. The room has been booked since the suggestion was made: `Error: That suggestion is no longer valid: ` followed by the reason, for example `room booked for E003 at 13:00-14:00.`
- 4b. Too few invitees can attend any more: `Error: That suggestion is no longer valid: only 3 of 6 invitees can attend, fewer than the minimum of 4.`
- 5a. The save fails. The change isn't applied and an `Error:` line gives the reason (UC-07).

### UC-10 Cancel a scheduled event

| Item | Details |
|---|---|
| Requirement | FR-05 |
| Goal | Call off a meeting while keeping its history, and free the room for other events. |
| Trigger | The organizer chooses 16 (Cancel scheduled event). |
| Success end condition | The event is CANCELLED, keeps its details and responses, and its room and time are free again. |
| Failure end condition | The event is left exactly as it was. |

Main flow:

1. The organizer chooses 16 and enters the event ID (E002).
2. The system shows the booking and explains that responses are kept, the room is released, and a cancelled event can't be scheduled again.
3. At `Type YES to cancel it:` the organizer types `YES`.
4. The system saves the event as CANCELLED and prints `Cancelled E002 Board game night; R01 is free again.`

Alternate flows:

- 3a. The organizer types anything other than `YES` (including `yes` or a blank line). The system prints `Not cancelled; nothing changed.`

Exceptions (each prints an `Error:` line, nothing changes, and no confirmation is asked):

- 1a. The event doesn't exist: `Error: No event with ID E404.`
- 1b. The event isn't scheduled: `Error: Only SCHEDULED events can be cancelled; event E004 is DRAFT.`

### UC-11 Record attendance responses

| Item | Details |
|---|---|
| Requirement | FR-06 |
| Goal | Track who has said they will come, without letting anyone accept a meeting they can't attend. |
| Trigger | The organizer chooses 17 (Record response), or removes availability (option 8). |
| Success end condition | The invitee's response is saved. ACCEPTED responses always match the invitee's availability and never overlap each other. |
| Failure end condition | The event and the invitee's availability are left exactly as they were. |

Main flow:

1. The organizer chooses 17 and enters the event ID (E001), the student ID (S001) and the response (`ACCEPTED`). The response is not case-sensitive.
2. For ACCEPTED, the system checks that the student is available for the whole booking and has not ACCEPTED another SCHEDULED event that overlaps it.
3. The system saves the response and prints `Recorded ACCEPTED for student S001 on event E001.`

Alternate flows:

- 1a. The response is DECLINED or PENDING. It is saved without the step 2 checks, and any commitment from an earlier ACCEPTED is released.
- 1b. The response is the same as the current one. Nothing is written.
- A1. Viewing a scheduled event shows `Eligible participants:` (how many invitees could attend now) separately from the `Accepted:`, `Pending:` and `Declined:` counts.
- A2. The organizer removes availability (UC-04, 1a) that does not overlap any ACCEPTED booking. It is removed as usual.

Exceptions (each prints an `Error:` line, and nothing changes):

- 1c. The event isn't scheduled: `Error: Only SCHEDULED events can have responses updated; event E004 is DRAFT.`
- 1d. The student isn't invited: `Error: Student S012 is not an invitee of event E001.`
- 1e. The response isn't one of the three: `Error: Invalid attendance response. Use PENDING, ACCEPTED or DECLINED.`
- 2a. The student isn't free for the whole booking: `Error: Cannot accept event E001: not available 13:00-15:00.`
- 2b. The student has accepted an overlapping event: `Error: Cannot accept event E005: already accepted E001.`
- A2a. Removing availability would leave an ACCEPTED booking uncovered: `Error: Cannot remove availability for student S001; conflicts with accepted events: E001.`

### UC-12 List events and export a roster

| Item | Details |
|---|---|
| Requirement | FR-07 |
| Goal | Find events by date or status, and hand an event's roster to someone else as a spreadsheet. |
| Trigger | The organizer chooses 13 (List events) or 18 (Export roster). |
| Success end condition | The matching events are listed, or a new UTF-8 CSV file holds one row per invitee. |
| Failure end condition | No records change, and no existing file is overwritten. |

Main flow (export):

1. The organizer chooses 18 and enters the event ID (E001) and a destination file (`e001-roster.csv`).
2. The system writes a new file with the header `student_id,name,email,response` and one row per invitee, in invitation order.
3. Values containing a comma, a double quote or a line break are quoted, with quotes doubled.
4. The system prints `Event roster exported successfully.`

Alternate flows:

- A1. The organizer chooses 13 and enters an optional date and an optional status (`DRAFT`, `SCHEDULED` or `CANCELLED`, any case). Blank means no filter. Matching events are listed by first date, then ID, each with its status, window, title and number of invitees.
- A1a. With a date filter, a SCHEDULED event matches on its booked date, and a DRAFT or CANCELLED event matches if the date is inside its window.
- A1b. Nothing matches. The system prints `No events.`

Exceptions (each prints an `Error:` line, and nothing changes):

- 1a. The event doesn't exist: `Error: No event with ID E404.`
- 1b. The destination is blank: `Error: Destination file is required.`
- 1c. The destination isn't a valid path: `Error: Invalid destination path.`
- 2a. The file already exists or can't be written: `Error: Could not export roster: ` followed by the reason. An existing file is never overwritten.
- A1c. The date is invalid: `Error: Date must be a real date written YYYY-MM-DD, such as 2026-11-02.`
- A1d. The status is invalid: `Error: Invalid event status.`

### UC-13 Undo and redo changes

| Item | Details |
|---|---|
| Requirement | FR-08 |
| Goal | Take back a mistake, or put it back, without re-entering anything. |
| Trigger | The organizer chooses 19 (Undo last change) or 20 (Redo last undone change). |
| Success end condition | The data is exactly as it was before (undo) or after (redo) the change, and is saved. |
| Failure end condition | The data and the history are left as they were. |

Main flow:

1. The organizer schedules E001 (UC-09), then chooses 19.
2. The system restores the event to DRAFT with no room, saves it and prints `Undone: Schedule event E001 Capstone project meeting in R01 on 2026-11-02 13:00-15:00`. R01 is free at that time again.
3. The organizer chooses 20. The system schedules E001 again, saves it and prints `Redone:` with the same description.

Alternate flows:

- 1a. Any successful change can be undone: adding or editing a student, adding or removing availability, creating or editing a draft, scheduling, cancelling and recording a response. Changes are undone newest first.
- 1b. Undoing an add removes the record, and its ID is used again by the next add.
- 3a. After an undo, the organizer makes a new change. Everything that could be redone is cleared.
- 3b. The organizer quits after an undo. The restored state is what loads next time. The history itself is not kept between sessions.

Exceptions:

- 1c. Nothing has been changed in this session: `Error: Nothing to undo.` (or `Error: Nothing to redo.`).
- 1d. A rejected change, a read, a list or a roster export is never recorded, so undo skips over it to the last successful change.
- 2a. The save fails during undo or redo. An `Error:` line gives the reason, nothing changes, and the change can be undone or redone again.

## Acceptance Criteria

### AC-08 Get explained scheduling suggestions (UC-08)

User story: As the organizer, I want to see the best rooms and times for a draft, and who can't come and why, so that I can choose a meeting time with confidence.

Unless stated otherwise, the setup is: students S001-S006, with S001-S005 free 13:00-14:00 on 2026-11-03 and S006 not free, and draft E001 inviting all six for 60 minutes on 2026-11-03 with a whiteboard required.

- **AC-08.1** Given the setup with minimum attendance 4, when the organizer asks for suggestions, then the first suggestion is `R01 Maple Hall 101  2026-11-03 13:00-14:00  5 of 6 eligible`, lists S001-S005 as eligible, and gives `S006 Farah Haddad: not available 13:00-14:00`.
- **AC-08.2** Given the setup with minimum attendance 6, when the organizer asks for suggestions, then no suggestion is shown, and the output says 81 candidates were rejected for the room and 108 for attendance.
- **AC-08.3** Given a room that seats 5 and 6 invitees, when suggestions are generated, then that room is never suggested and is counted as rejected for the room with the reason `room holds 5, event invites 6`.
- **AC-08.4** Given a room that lacks a required feature, when suggestions are generated, then it is never suggested and its reason names the missing feature.
- **AC-08.5** Given a room booked 13:00-14:00 by a SCHEDULED event, when suggestions are generated for that day, then 14:00-15:00 in that room can be suggested, and any candidate overlapping 13:00-14:00 in that room is rejected for the room.
- **AC-08.6** Given an invitee who has ACCEPTED a SCHEDULED event that overlaps a candidate, when suggestions are generated, then that invitee is not eligible for the candidate and the reason names the accepted event, for example `already accepted E002`.
- **AC-08.7** Given an invitee with a PENDING or DECLINED response to an overlapping event, when suggestions are generated, then that response does not make them ineligible.
- **AC-08.8** Given several qualifying candidates, when suggestions are generated, then they are ordered by most eligible invitees, then earliest date and time, then fewest unused seats, then room ID. With the setup and minimum 4, the order is R01, R04, R02, R06.
- **AC-08.9** Given more than five qualifying candidates, when suggestions are generated, then exactly five are shown.
- **AC-08.10** Given the same data, when suggestions are generated 10 times, then all 10 results are identical.
- **AC-08.11** Given an event of 60 minutes, when suggestions are generated, then the earliest start considered is 08:00 and the latest is 21:00, and no candidate ends after 22:00.
- **AC-08.12** Given a candidate where every invitee is eligible, when it is shown, then its explanation says `Not eligible: none`.
- **AC-08.13** Given an event ID that doesn't exist, when the organizer asks for suggestions, then `Error: No event with ID E404.` is shown and the menu returns.
- **AC-08.14** Given a SCHEDULED or CANCELLED event, when the organizer asks for suggestions, then an error says only DRAFT events can get suggestions.
- **AC-08.15** Given any data, when suggestions are generated, then no event, reservation or response is changed.

### AC-09 Schedule an event from a suggestion (UC-09)

User story: As the organizer, I want to confirm one of the suggestions so that the room is reserved, but only if it is still valid.

- **AC-09.1** Given draft E001 with suggestions, when the organizer picks suggestion 1, then E001 is SCHEDULED with that room and time, `Scheduled ...` is printed, and every response is still PENDING.
- **AC-09.2** Given a scheduled E001 in R01 on 2026-11-02 13:00-15:00, when suggestions are generated for another draft on that day, then R01 is not suggested for any time overlapping 13:00-15:00.
- **AC-09.3** Given a suggestion for R01 that was shown, when another event books R01 at an overlapping time before it is confirmed, then confirming is rejected with `That suggestion is no longer valid:` and the room's reason, and no record changes.
- **AC-09.4** Given a suggestion that was shown, when availability changes so that fewer than the minimum can attend before it is confirmed, then confirming is rejected with the number who can attend and the minimum, and no record changes.
- **AC-09.5** Given the suggestion list, when the organizer leaves the choice blank, then `Nothing scheduled; E001 is still a draft.` is printed and nothing changes.
- **AC-09.6** Given five suggestions, when the organizer enters 0, 6 or a word, then an error says the number must be 1-5 (or must be a whole number), and nothing changes.
- **AC-09.7** Given a SCHEDULED event, when the organizer tries to schedule it again, then an error says only DRAFT events can be scheduled.
- **AC-09.8** Given a CANCELLED event, when the organizer tries to schedule it, then an error says it is CANCELLED and cannot be scheduled again.
- **AC-09.9** Given a scheduled event, when CampusPlan is restarted, then the event is still SCHEDULED with the same room and time.
- **AC-09.10** Given a room booked 13:00-14:00, when another event is scheduled in the same room at 14:00-15:00, then it is accepted.

### AC-10 Cancel a scheduled event (UC-10)

User story: As the organizer, I want to cancel a meeting after confirming it, so that I don't cancel by accident and the room becomes free.

- **AC-10.1** Given scheduled E002, when the organizer chooses to cancel it, then the booking is shown and `Type YES to cancel it:` is asked before anything changes.
- **AC-10.2** Given the cancel prompt, when the organizer types `YES`, then E002 is CANCELLED and the message says the room is free again.
- **AC-10.3** Given the cancel prompt, when the organizer types anything other than `YES` (for example `yes`, `no` or a blank line), then `Not cancelled; nothing changed.` is printed and E002 is still SCHEDULED.
- **AC-10.4** Given a cancelled event, when it is viewed, then its details and every invitee's response are unchanged.
- **AC-10.5** Given E002 was cancelled, when suggestions are generated for another event, then E002's former room and time can be suggested, and its invitees' ACCEPTED responses no longer make them ineligible.
- **AC-10.6** Given a DRAFT or CANCELLED event, when the organizer tries to cancel it, then an error says only SCHEDULED events can be cancelled, and no confirmation is asked.

### AC-11 Record attendance responses (UC-11)

User story: As the organizer, I want to record who has accepted or declined so that I know who is coming, and so no one is committed to two meetings at once.

Setup: E001 is scheduled in R01 on 2026-11-02 13:00-15:00, and S001-S005 are free for that time.

- **AC-11.1** Given the setup, when S001's response is recorded as ACCEPTED, then it is saved and `Recorded ACCEPTED for student S001 on event E001.` is printed.
- **AC-11.2** Given the setup, when S006, who isn't free 13:00-15:00, is recorded as ACCEPTED, then an error says they are not available, and their response stays PENDING.
- **AC-11.3** Given a student free only 13:00-14:00, when they are recorded as ACCEPTED for 13:00-15:00, then it is rejected, because they must be free for the whole booking.
- **AC-11.4** Given S001 has ACCEPTED E001, when S001 is recorded as ACCEPTED for another scheduled event that overlaps 13:00-15:00, then an error names E001 and nothing changes.
- **AC-11.5** Given S001 has ACCEPTED E001, when S001 accepts another event at 15:00-16:00 the same day, then it is accepted, because the bookings only touch.
- **AC-11.6** Given S001 has ACCEPTED E001, when the response is changed to DECLINED or PENDING, then it is saved and S001 can accept another event at that time.
- **AC-11.7** Given a DRAFT or CANCELLED event, when a response is recorded, then an error says only SCHEDULED events can have responses updated.
- **AC-11.8** Given a student who isn't invited, when a response is recorded for them, then an error says they are not an invitee.
- **AC-11.9** Given the response prompt, when the organizer enters something other than PENDING, ACCEPTED or DECLINED, then `Error: Invalid attendance response. Use PENDING, ACCEPTED or DECLINED.` is printed.
- **AC-11.10** Given S001 has ACCEPTED E001, when availability that overlaps 13:00-15:00 on 2026-11-02 is removed for S001, then the removal is rejected with an error naming E001, and the availability is unchanged.
- **AC-11.11** Given S001 has ACCEPTED E001, when availability that does not overlap 13:00-15:00 is removed, then it is removed.
- **AC-11.12** Given a scheduled event, when it is viewed, then the eligible count is shown separately from the accepted, pending and declined counts.
- **AC-11.13** Given recorded responses, when CampusPlan is restarted, then every response is the same.

### AC-12 List events and export a roster (UC-12)

User story: As the organizer, I want to find events by date and status, and export a roster, so that I can share who is invited and who is coming.

- **AC-12.1** Given events in several states, when the organizer lists events with a status of SCHEDULED, then only scheduled events are listed.
- **AC-12.2** Given a scheduled event booked on 2026-11-02 with a window of 2026-11-02 to 2026-11-04, when the organizer lists events for 2026-11-03, then that event is not listed.
- **AC-12.3** Given a draft with a window of 2026-11-02 to 2026-11-04, when the organizer lists events for 2026-11-03, then the draft is listed.
- **AC-12.4** Given a date and a status, when both are entered, then only events matching both are listed.
- **AC-12.5** Given no matching events, when the list is filtered, then `No events.` is printed.
- **AC-12.6** Given an invalid date or status, when the list is filtered, then an `Error:` line is shown and the menu returns.
- **AC-12.7** Given E001, when its roster is exported, then the new file is UTF-8, its first line is `student_id,name,email,response`, and it has one row per invitee in invitation order with each current response.
- **AC-12.8** Given an invitee whose name contains a comma, a double quote or a line break, when the roster is exported and read back with a CSV parser, then the name is exactly the same.
- **AC-12.9** Given a destination file that already exists, when the roster is exported, then an error is shown and the existing file is unchanged.
- **AC-12.10** Given an unknown event ID, a blank destination or an invalid path, when the roster is exported, then an `Error:` line is shown and no file is created.
- **AC-12.11** Given any export, when it finishes, then no stored record has changed.

### AC-13 Undo and redo changes (UC-13)

User story: As the organizer, I want to undo and redo my changes so that a mistake is easy to take back.

- **AC-13.1** Given a student was just added, when the organizer undoes, then the student is gone and `Undone: Add student S001 ...` is printed; when the organizer then redoes, the student is back with the same ID.
- **AC-13.2** Given 20 successful changes of different kinds, when the organizer undoes 20 times, then the data is back to how it was before the first change; when the organizer redoes 20 times, the data matches the state after the last change.
- **AC-13.3** Given a change was undone, when the organizer makes a new change, then redo reports `Error: Nothing to redo.`
- **AC-13.4** Given a rejected change (for example a duplicate email), when the organizer undoes, then the last successful change is undone instead.
- **AC-13.5** Given a roster was exported after a change, when the organizer undoes, then the change before the export is undone and the CSV file is kept.
- **AC-13.6** Given E001 was just scheduled, when the organizer undoes, then E001 is DRAFT with no room, and its former room and time can be suggested for another event.
- **AC-13.7** Given E001 was just cancelled, when the organizer undoes, then E001 is SCHEDULED again with its room and time.
- **AC-13.8** Given a response was just changed, when the organizer undoes, then the previous response is restored.
- **AC-13.9** Given a change was undone, when CampusPlan is restarted, then the restored state is loaded and `Error: Nothing to undo.` is shown, because the history is not kept between sessions.
- **AC-13.10** Given a new session with no changes, when the organizer chooses undo or redo, then `Error: Nothing to undo.` or `Error: Nothing to redo.` is shown.
- **AC-13.11** Given the save fails during an undo, when the error is shown, then the data file is unchanged and the change can still be undone.

## Non-Functional Requirements added in P2

The team NFRs in `requirements.pdf` still apply. P2 adds one measured target from the brief:

| ID | Label | Quality | Requirement | Applies to | How we verify it |
|---|---|---|---|---|---|
| Brief NFR-03 (refines team NFR-07) | Suggestions are fast | Performance | For a draft with 20 invitees and a 7-day window, with 20 rooms and 100 existing events, suggestions shall finish within 2 seconds, not counting startup. | UC-08, UC-09 | `SchedulingPerformanceTest` runs the search 10 times on a generated dataset of that size, and every run must finish within 2 seconds |
