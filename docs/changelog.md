# Changelog

All notable changes to CampusPlan, by release. Each entry links the GitHub issue (where one exists) and the pull request that delivered it. Repository: <https://github.com/wharfman/SENG300Project>.

Only FR-06 and FR-07 were tracked as GitHub issues in P2. FR-04, FR-05 and FR-08 were tracked through their pull requests only, so those entries link the pull request.

## [Unreleased] - P3

### Added

- **CR-01 (FR-09) Room closures.** Options 21, 22 and 23 add, remove and list room closures, using the same date and time rules as availability. An exact duplicate is rejected; overlapping closures are kept separately and block their combined time. Adding a closure names the scheduled events that now need a replan, and removing one names those that no longer do. Adding and removing can be undone and redone. New classes: `RoomClosures`, `ClosureRepository`, `InMemoryClosureRepository`, `ClosureService` and `RoomOpenRule`.
- **NEEDS_REPLAN flag.** A scheduled event whose room is closed during its time is shown as `SCHEDULED NEEDS_REPLAN` in the event list, and its view names the closures. The flag is worked out from the current closures and never saved, so it clears when the last overlapping closure is removed or the event is cancelled. The event keeps its status, room, time and responses.
- **Tests.** `RoomClosuresTest`, `RoomOpenRuleTest`, `SchedulingServiceClosureTest`, `ClosureServiceTest`, `JsonDataStoreMigrationTest` and `CampusPlanCliClosureAcceptanceTest` (479 tests in total).
- **Documents.** `requirements-p3.md` with the CR-01 change-impact analysis, use cases UC-14 to UC-16, acceptance criteria AC-14 to AC-16, migration approach and ADR-006.
- **CR-02 (FR-10) Replacement plans.** Option 24 provides replacement suggestions for scheduled events using their original planning constraints. The current reservation is excluded, and only the event's own reservation and accepted commitments are ignored during replacement evaluation. All other conflicts and closures still apply. Issue [#15](https://github.com/wharfman/SENG300Project/issues/15).
- **Replacement preview and confirmation.** The organizer can review the original and proposed reservation, eligible students, students losing eligibility and attendance responses that would reset. Confirmation requires `YES` and revalidates the replacement. Discarded or rejected previews leave the original event unchanged.
- **Rescheduling history.** Option 25 displays previous reservations and their attendance responses. History is immutable, survives restart and remains available after cancellation. New classes: `ReschedulingHistoryEntry` and `ReplacementPreview`.
- **CR-02 undo and redo.** A confirmed replacement is one reversible command. Undo restores the complete previous reservation, responses and history; redo restores the replacement. A restored event may still need replanning.
- **CR-02 tests.** `EventReschedulingTest` (11), `ReplacementSuggestionTest` (14), `ReplacementPreviewTest` (25), `ReschedulingPersistenceTest` (9) and `CampusPlanCliReschedulingAcceptanceTest` (16). Adds 75 automated tests, bringing the CR-02 branch total to 554 passing tests. Manual acceptance testing also verified the complete replacement workflow and P2 migration.
- **CR-02 documents.** Updated `requirements-p3.md` and its PDF with change-impact analysis, UC-17 and UC-18, 40 acceptance criteria, persistence approach and ADR-007. Updated `traceability.csv` with 47 FR-10 entries covering all 75 new tests. Updated the architecture, pattern catalogue, README and test strategy.

- **FR-11 handover documents.** `user_guide.pdf` (setup, every menu option 0 to 25, data files, migration and troubleshooting, with real output), `change_impact.pdf` (impact of both change requests by layer, contract changes, migration and risk-based regression evidence), `known_issues.csv` (18 entries with severity, workaround and status, including the open P2 gaps D1 to D4) and `final_retrospective.pdf` (P1 to P3, review of the P2 actions, lessons). Markdown sources are kept next to each PDF.
- **FR-11 traceability.** Six FR-11 rows in `traceability.csv` replace the planned row: repeatable build (554 tests passing with `./mvnw verify`), integrated manual run, error handling, user guide, known issues and change impact.

### Changed

- **Data file format version 3.** Adds a `closures` list and a rescheduling `history` list on every event. Each confirmed replacement records the previous room, reservation interval and attendance responses. Version 1 and 2 files load without edits, with empty closures and history, and the original is copied to `campusplan.json.v1-backup` or `.v2-backup` before the first save over it. A failed backup saves nothing.
- **Scheduling respects closures.** A closed room is never suggested or scheduled at an overlapping time and counts as a room rejection. Confirming a suggestion whose room has since been closed is rejected. ACCEPTED is rejected for an event whose room is closed during its time; PENDING and DECLINED are still saved.
- **`SchedulingService` and `CampusPlanCli`** take the closure store and `ClosureService`, and `Main` wires them.
- **Attendance responses during replacement.** A room-only replacement preserves all existing responses. A changed date or time resets every response to PENDING. The original responses remain available in rescheduling history.
- **Scheduling and command reuse.** `SchedulingService` shares suggestion generation between original scheduling and replacement planning. Replacement preview and confirmation reuse the existing Strategy rules. `SaveRecordCommand` handles the complete replacement without requiring a composite command or separate history repository.

## [p2] - 2026-11-30

### Added

- **FR-04 Scheduling suggestions.** Option 14 shows the top five rooms and times for a draft event. Each suggestion lists the eligible invitees and the reason each other invitee can't attend. When nothing qualifies, it shows how many candidates were rejected for the room and how many for attendance. Rules are separate Strategy classes (`CapacityRule`, `FeatureRule`, `RoomFreeRule`, `AvailabilityRule`, `NoConflictRule`). Pull request [#6](https://github.com/wharfman/SENG300Project/pull/6).
- **FR-05 Confirm and cancel.** Option 15 schedules a chosen suggestion after checking it again against the current data, reserving the room and time. A stale suggestion is rejected and nothing changes. Option 16 cancels a scheduled event after the organizer types `YES`: the record and responses are kept, the room is released, and the event can't be scheduled again. Pull request [#7](https://github.com/wharfman/SENG300Project/pull/7).
- **FR-07 Event lists and roster export.** Option 13 filters events by date and status. Option 18 exports an event's roster as UTF-8 CSV with the header `student_id,name,email,response`, quoting commas, quotes and line breaks, and refusing to overwrite an existing file. Issue [#8](https://github.com/wharfman/SENG300Project/issues/8), pull request [#9](https://github.com/wharfman/SENG300Project/pull/9).
- **FR-06 Attendance responses.** Option 17 records PENDING, ACCEPTED or DECLINED for an invitee of a scheduled event. ACCEPTED needs full availability and no overlapping accepted event. Removing availability that an ACCEPTED response depends on is rejected and names the events. Viewing a scheduled event shows the eligible count separately from the response counts. Issue [#10](https://github.com/wharfman/SENG300Project/issues/10), pull request [#11](https://github.com/wharfman/SENG300Project/pull/11).
- **FR-08 Undo and redo.** Options 19 and 20 undo and redo every successful change in the session, through the Command pattern (`Command`, `CommandHistory`, `SaveRecordCommand`). A new change clears redo. Failed changes and exports are not recorded. Undoing a confirmation restores DRAFT and frees the room. Pull request [#12](https://github.com/wharfman/SENG300Project/pull/12).
- **Brief NFR-03 timing test.** `SchedulingPerformanceTest` checks that suggestions for 20 invitees, 20 rooms, a 7-day window and 100 existing events finish within 2 seconds, over 10 runs.
- **Retained P2 data file.** `sample-data/campusplan-p2.json`, saved by the P2 application with scheduled, cancelled and draft events and recorded responses, plus `SampleDataTest#p2FileLoadsUnchanged`. P3 will use it to test migration.
- **Documents.** `pattern_catalogue.md` and `.pdf`, this changelog, P2 use cases and acceptance criteria (`requirements-p2.md`), and updates to `design.md` (interface contracts 2.2 to 2.5, patterns, ADR-003 to ADR-005), `plan.md`, `traceability.csv` and the test strategy.

### Changed

- **Data file format version 2.** A SCHEDULED event stores its `roomId` and `slot`. Version 1 files from P1 still load and are saved as version 2 after the next change. A scheduled event that refers to an unknown room is rejected on load. Pull request [#7](https://github.com/wharfman/SENG300Project/pull/7).
- **Viewing an event** shows its room and time once scheduled, and the eligible and response counts (pull requests [#7](https://github.com/wharfman/SENG300Project/pull/7) and [#11](https://github.com/wharfman/SENG300Project/pull/11)).
- **Every change goes through `CommandHistory`**, including the P1 student, availability and draft event operations, so they can be undone. Pull request [#12](https://github.com/wharfman/SENG300Project/pull/12).
- **Plan:** FR-04 and FR-05 were reassigned to Gavin Kyle and FR-08 to Omar Almishri (`plan.md` section 6.3).

## [p1] - 2026-10-26

### Added

- **FR-01 Students and rooms.** Add, edit, view and search students with duplicate emails rejected ignoring case; list and filter the 7-room catalogue by capacity and features. Pull request [#2](https://github.com/wharfman/SENG300Project/pull/2).
- **FR-02 Availability and draft events.** Add and remove free time in 30-minute steps within 08:00-22:00, merged per date; create, edit, view and list draft events. Pull request [#5](https://github.com/wharfman/SENG300Project/pull/5).
- **FR-03 Storage and sample data.** One versioned JSON data file saved after every change through a temporary file; corrupt or newer files refused without being changed, with the option to set them aside; two sample datasets offered on first start. Pull request [#5](https://github.com/wharfman/SENG300Project/pull/5).
- Project skeleton with the Maven Wrapper and JUnit 5 (pull request [#1](https://github.com/wharfman/SENG300Project/pull/1)); README, requirements, design, plan, clarifications, traceability and test report (pull requests [#3](https://github.com/wharfman/SENG300Project/pull/3) and [#4](https://github.com/wharfman/SENG300Project/pull/4)).
