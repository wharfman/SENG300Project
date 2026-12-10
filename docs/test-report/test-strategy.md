# CampusPlan Test Strategy

## Test levels

| Level | Test classes | What they check |
|---|---|---|
| Unit | `StudentTest`, `RoomTest` | Validation and normalisation inside each domain record |
| Unit | `AvailabilityIntervalTest`, `AvailabilityTest` | 30-minute boundaries, opening hours, start before end, half-open overlap, merging overlapping and touching intervals, removing and splitting, full coverage of an event |
| Unit | `RoomClosuresTest` | CR-01 closure rules: an exact duplicate rejected, overlapping and adjacent closures kept separately and blocking their union, only the exact closure removed, times that only touch or are on another date not blocked |
| Unit | `EventDetailsTest`, `EventTest` | Every draft limit on both sides (title, invitees, window, duration, minimum attendance), PENDING responses, responses kept on edit, only DRAFT editable, only a SCHEDULED event has a room and time, only a DRAFT can be scheduled and only a SCHEDULED event cancelled (responses kept both times) |
| Unit | `StudentServiceTest`, `RoomServiceTest`, `AvailabilityServiceTest`, `EventServiceTest` | Application rules: ID assignment, duplicate emails, unknown students and events, sorting, and that every rejected operation leaves storage unchanged. Tested against the in-memory repositories. |
| Unit | `EventServiceTest` (FR-07) | Optional date and status filters, combined filters, inclusive date window boundaries, actual scheduled dates, cancelled event date windows and preservation of existing event ordering |
| Unit | `RosterExportServiceTest` | FR-07 CSV header and contents, escaping commas, quotation marks and line breaks, UTF-8 encoding, attendance responses, unknown events, invalid destinations, prevention of overwriting and preservation of application records |
| Unit | `CapacityRuleTest`, `FeatureRuleTest`, `RoomFreeRuleTest`, `AvailabilityRuleTest`, `NoConflictRuleTest` | Each FR-04 scheduling rule on its own, with the reason it gives: capacity at and one below the invitee count, missing features named, adjacent bookings allowed and every kind of overlap rejected, full versus partial availability, ACCEPTED conflicts versus PENDING, DECLINED and adjacent events |
| Unit | `SchedulingServiceTest` | FR-04 suggestion search over in-memory storage: every brief section 3 acceptance example, the full ranking order, the five-suggestion limit, 10 repeated searches giving the same result, opening-hour boundaries, the no-result counts, rejected searches, and that searching changes nothing |
| Unit | `SchedulingServiceConfirmTest`, `SchedulingServiceCancelTest` | FR-05 over in-memory storage: confirming schedules and reserves the room without accepting anyone; stale choices (room booked since, too few eligible since) and invalid ones are rejected with every stored event unchanged; cancelling keeps the record and responses and frees the room and accepted time; cancelled events can't be scheduled again |
| Unit | `EventTest`, `SchedulingServiceTest` (FR-06) | Attendance response validation, preservation of event details, full and partial availability, overlapping and adjacent accepted events, repeated acceptance, commitment release, invalid responses and eligibility calculated independently of attendance responses |
| Unit | `AvailabilityServiceTest` (FR-06) | Rejection of partial and complete availability removals that invalidate accepted commitments, adjacent removals allowed, PENDING and DECLINED responses and cancelled events ignored, identification of multiple conflicting events and preservation of existing availability |
| Unit | `RoomOpenRuleTest` | CR-01 room rule: overlapping times rejected with `room closed 13:00-15:00`, touching times, other rooms and other dates allowed, every overlapping closure named |
| Unit | `SchedulingServiceClosureTest` | CR-01 over in-memory storage: closed candidates counted as room rejections and never suggested, a stale suggestion rejected on confirm, ACCEPTED blocked while DECLINED and PENDING are saved, commitments of a flagged event kept, and the NEEDS_REPLAN flag (overlap only, cleared by removing the last closure or cancelling, back after undoing the cancel, never on drafts) |
| Unit | `ClosureServiceTest` | CR-01 closure workflows: add, duplicate, unknown room and invalid times rejected, exact removal, listing by room, affected events, undo and redo of adding and removing (with the flag following), and rejected changes not recorded |
| Unit | `CommandHistoryTest` | FR-08 history rules: undo newest first, redo in original order, a new change clears redo, 25 operations undone and redone, a failed command not recorded, nothing to undo or redo, and a failed undo or redo staying on its stack |
| Unit | `ScheduleUndoTest` | FR-08 for scheduling over in-memory storage: undoing a confirmation restores DRAFT and frees the room for another event, redo, a new booking clearing redo, undoing a cancellation, a rejected confirmation not recorded, undoing and redoing attendance responses (restoring the earlier response), unchanged or rejected responses not recorded, and undoing a response before its scheduling |
| Unit | `EventReschedulingTest` (11 tests) | CR-02 domain rules: immutable rescheduling history, room-only response preservation, date and time changes resetting responses, identical replacement rejection, invalid event statuses and preservation of earlier history |
| Unit | `ReplacementSuggestionTest` (14 tests) | CR-02 replacement suggestions: original planning constraints, exclusion of the current reservation and accepted commitments, other event conflicts, room closures, adjacent intervals, no qualifying replacements and read-only suggestion generation |
| Unit | `ReplacementPreviewTest` (25 tests) | CR-02 preview and confirmation: eligibility recalculation, students losing eligibility, response resets, stale previews, changed availability, new reservations and closures, complete undo and redo, restoration of flagged events and preservation of earlier history |
| Integration | `UndoRedoIntegrationTest` | FR-08 over a real data file: undo and redo of every student, availability and event change, IDs reused after undoing a create, unchanged edits and covered availability not recorded, rejected input not recorded, 20 mixed operations undone to empty and redone, the restored state reloaded after a restart, and a failed undo save leaving the file unchanged |
| Integration | `JsonRoomRepositoryTest` | Room catalogue JSON parsed with Jackson, and checks across the whole catalogue (duplicate IDs and names, malformed or empty JSON, missing file) |
| Integration | `RoomCatalogueIntegrationTest` | `RoomService` working over the real seed catalogue loaded by `JsonRoomRepository` |
| Integration | `JsonDataStoreTest` | Real JSON round trips in JUnit temporary folders: IDs kept, UTF-8, corrupt and invalid files rejected without change, line and column in errors, failed and interrupted saves, unchanged saves not written, setting a corrupt file aside, seed loading, scheduled events saved with their room and time, version 1 files still loading, a scheduled event with an unknown room rejected, closures surviving a restart, bad closures (unknown room, duplicate closure, two entries for one room) rejected, a failed closure save adding nothing, and a room whose closures were all removed not counting as data. Files are saved as format version 3. |
| Integration | `JsonDataStoreMigrationTest` | CR-01 migration on a copy of the retained P2 file: every record kept with no closures and empty history, a copy cut off halfway refused unchanged with no backup, opening without a change writes nothing, the first save backs up the original bytes once, an existing backup never replaced, version 1 backed up as `v1-backup`, version 3 not backed up, a failed backup saving nothing, version 4 refused, seed data not backed up |
| Integration | `ReschedulingPersistenceTest` (9 tests) | CR-02 persistence: room-only and time-changing replacements surviving restart, multiple history entries, closures and history, persisted undo and redo results, cancellation preserving history, P2 migration, malformed history rejection and failed replacement saves leaving memory and stored data unchanged |
| Integration | `SampleDataTest` | Both sample files in `sample-data/` load, meet the size rules, and have (or lack) a valid suggestion as documented; the retained P2 file loads with every status, reservation and response, unchanged |
| Performance | `SchedulingPerformanceTest` | Brief NFR-03: suggestions for 20 invitees, 20 rooms, a 7-day window and 100 existing events finish within 2 seconds, checked in 10 repeated runs |
| Acceptance | `CampusPlanCliAcceptanceTest` | End-user scenarios from UC-02 and UC-03, run by typing operator input into the CLI and checking the printed output |
| Acceptance | `CampusPlanCliPlanningAcceptanceTest` | UC-01 and UC-04 to UC-07 through the CLI over a real data file, including the P1 demo: add students, duplicate rejected, availability, room filter, draft, restart |
| Acceptance | `CampusPlanCliPlanningAcceptanceTest` (FR-07) | Event filtering by date and status, combined filters, invalid filter inputs, CSV export through the CLI, invalid event IDs and destination paths, prevention of overwriting and continued CLI operation after rejected inputs |
| Acceptance | `CampusPlanCliSuggestionAcceptanceTest` | FR-04 through the CLI over the seed catalogue: the explained suggestions, their ranked order, the no-result message with both counts, and an unknown event |
| Acceptance | `CampusPlanCliSchedulingAcceptanceTest` | FR-05 through the CLI over a real data file: scheduling a picked suggestion, blank and bad choices, the brief's adjacent and overlapping bookings, scheduling twice, cancelling only after `YES`, the room freed after cancelling, and the booking surviving a restart |
| Acceptance | `CampusPlanCliSchedulingAcceptanceTest` (FR-06) | Recording and changing attendance responses, invalid response inputs, availability and overlapping commitment rejection, separate eligibility and response counts, protection of accepted availability, responses and commitments surviving restart, rejected mutations preserving the data file and compatibility with FR-07 roster export |
| Acceptance | `CampusPlanCliUndoAcceptanceTest` | FR-08 through the CLI over a real data file: options 19 and 20, nothing to undo or redo, a new change clearing redo, rejected input and exports not undone, undoing scheduling surviving a restart while the history does not, undoing a cancellation, 21 changes undone and redone, and undoing an acceptance so its protected availability can be removed, after which the acceptance cannot be redone |
| Acceptance | `CampusPlanCliClosureAcceptanceTest` | CR-01 through the CLI over a copy of the P2 file: options 21 to 23, the affected events named on add and remove, `SCHEDULED NEEDS_REPLAN` in the event list and the `Needs replan:` line in the view, the SCHEDULED filter, acceptance blocked while declining works, the roster export of a flagged event keeping its ACCEPTED responses, every closure error message, cancelling, undo and redo, and closures and the flag surviving a restart |
| Acceptance | `CampusPlanCliReschedulingAcceptanceTest` (16 tests) | CR-02 through the CLI: options 24 and 25, room-only and time-changing previews, confirmation, discarded previews, blank and invalid selections, no qualifying replacements, history display, undo and redo, restart persistence, invalid event statuses and replacement of a flagged event loaded from the retained P2 file |
| Acceptance | `CorruptDataPromptTest` | The startup choice after a corrupt data file: quit by default, set aside only after YES |

Acceptance tests are fully automated. Every CLI scenario covered so far can be scripted without manual intervention. A restart is tested by running two CLI sessions against the same data file. Supplementary manual verification was also performed for FR-07 using the sample dataset and opening an exported CSV roster in Excel, and for FR-06 by recording and changing responses, checking eligibility, releasing commitments, removing availability, restarting the application and exporting the updated roster.

Supplementary manual acceptance testing for CR-02 was performed on 2026-12-08 using a separate copy of `sample-data/campusplan-p2.json`. The complete replacement workflow was verified through the CLI, including room closures, replacement suggestions, preview cancellation, confirmation, attendance response resets, history display, undo, redo and restart persistence. The migrated file was saved as format version 3, and the migration backup was verified to be byte-identical to the retained P2 sample using SHA-256.

The FR-04 examples with an event that is already `SCHEDULED` are tested at the service level, and the adjacent and overlapping booking examples are also run through the CLI now that events can be scheduled. With FR-06 implemented, overlapping accepted commitments are also tested through the CLI by scheduling two events and attempting to accept both for the same student.

`docs/traceability.csv` maps acceptance criteria from the P1, P2 and P3 requirements documents to their corresponding tests. FR-10 has 47 traceability entries covering all 75 new CR-02 automated tests.

## Test design techniques

- **Boundary values.** Tests use values on and just past each limit:
  - Student names of 1, 100 and 101 characters.
  - Room names of 1, 60 and 61 characters.
  - Room capacities of -1, 0, 1, 100 and 101.
  - A room filter capacity of 0.
  - A filter capacity of 41, one above the largest seed room.
  - Availability of exactly 08:00-22:00, a single 30-minute slot, 07:30 and 22:30.
  - Adjacent intervals 13:00-14:00 and 14:00-15:00 (half-open, no overlap).
  - Event titles of 1, 100 and 101 characters; 0, 1, 2, 20 and 21 invitees; windows of 1, 7 and 8 days.
  - Durations of -30, 0, 15, 30, 45, 90, 179, 180 and 210 minutes; minimum attendance of 0, 1, 2, n and n+1.
  - Scheduling: room capacity equal to the number of invitees and one less; a booking at 13:00-14:00 checked against 12:00-13:00 and 14:00-15:00 (allowed) and four overlapping times (rejected); availability that just covers the time or misses it by 30 minutes; the first (08:00) and last (21:00) start of the day for a 60-minute event; six valid options cut down to five.
  - Event filtering: the first and last days of the planning window, dates outside the window, and the actual scheduled date compared with the original planning window.
  - Room closures: a closure of 14:00-16:00 checked against 13:00-14:00 and 16:00-17:00 (allowed) and overlapping times (rejected); closures 14:00-16:00 and 15:00-17:00 blocking 14:00-17:00; adjacent closures 14:00-16:00 and 16:00-17:00; an event at 13:00-15:00 with a closure at 15:00-16:00 (not flagged).
  - Attendance responses: back-to-back accepted events allowed, overlapping accepted events rejected, full versus partial availability, and availability removals adjacent to or overlapping accepted commitments.
  - Replacement plans: identical room and time rejected, room-only changes preserving responses, date or time changes resetting responses, adjacent closures allowed, overlapping closures rejected and other accepted commitments remaining active.
- **Invalid-input partitions.** Each kind of bad input gets at least one case:
  - Names: null, empty and blank.
  - Emails: no `@`, two `@`, nothing before or after the `@`, and internal whitespace.
  - Unknown student IDs and event IDs.
  - A non-numeric filter capacity and an unknown room feature.
  - Room catalogues that are malformed, empty, missing, or contain duplicates.
  - Times off a 30-minute boundary, with seconds, or in the wrong format; impossible dates.
  - Data files that are cut off, empty, `null`, an array, a newer format version (99 and 4), or that hold an invalid record, a duplicate, a reference to a missing student, or a closure for a missing room.
  - Room closures: an unknown room, a duplicate closure, and removing a closure that doesn't exist exactly.
  - Event filtering: impossible dates and unknown event statuses.
  - Roster export: unknown event IDs, blank destination paths, malformed paths, nonexistent destination directories and existing destination files.
  - Attendance responses: unknown event IDs, non-invitees, null student IDs and responses, invalid response values, and attempts to change responses for draft or cancelled events.
  - Replacement plans: unknown events and rooms, draft and cancelled events, invalid selections, incorrect duration, insufficient eligible attendance, identical reservations, missing previews and stale confirmation attempts.
  - Rescheduling history: null entries, unknown historical rooms, missing intervals, invalid dates, missing attendance responses and null response values.
- **Normalisation cases.** Padded names, mixed-case emails, padded IDs and search queries, and features with mixed case, extra spaces or repeats.
- **Failure leaves state unchanged.** Rejected adds and edits are followed by a check that no record was saved or changed, and that no ID was used up. Failed saves are forced by putting a folder where the temporary file goes, and the test checks the data file is byte-for-byte unchanged. FR-06 also checks that rejected attendance responses and availability removals preserve existing records, including a byte-for-byte comparison of the JSON data file.
- **Exact messages.** Acceptance tests check the exact `Error:` and result messages given in `Requirements.pdf`.
- **Regression tests.** Every corrected defect gets a test, for example `CampusPlanCliAcceptanceTest#ignoresByteOrderMark`.
- **CSV formatting.** Exact CSV contents are checked for the required header, invitee ordering, attendance responses, commas, embedded quotation marks, carriage returns, line feeds and UTF-8 characters.
- **State transition testing.** CR-02 checks the complete event state before and after preview, confirmation, undo, redo, cancellation and restart. Assertions cover the event identity, reservation, status, attendance responses, history and derived NEEDS_REPLAN flag.
- **Stale proposal testing.** Repository data is changed between preview and confirmation to verify that changed events, availability, room reservations, closures and replacement consequences are rejected without modifying the original event.
- **Migration and atomicity testing.** CR-02 verifies that replacement history is correctly saved in format version 3, that the original P2 backup remains unchanged and that failed replacement saves leave both the event repository and data file unchanged.

Each test has a Given/When/Then `@DisplayName` describing the scenario it checks.

## P3 risk-based testing: CR-02

Testing priorities were based on the consequences of incorrect replacement behaviour, particularly loss of attendance responses, double booking, invalid replacements and corruption of existing data.

| Risk | Priority | Test approach | Result |
|---|---|---|---|
| Loss of the original reservation or responses | High | Verify complete immutable history after replacement and restart | Pass |
| Double booking a room | High | Exclude only the current event while retaining other room reservations | Pass |
| Conflicting accepted attendance commitments | High | Verify that other events' accepted commitments restrict replacement eligibility | Pass |
| Scheduling into a closed room | High | Test overlapping and adjacent closures, including closures added after preview | Pass |
| Confirming a stale replacement | High | Change the original event or replacement consequences before confirmation | Pass |
| Incorrect attendance response resets | High | Compare room-only replacements with date and time changes | Pass |
| Partial replacement or failed storage operation | High | Force a failed save and compare memory, stored bytes and command history | Pass |
| Incomplete undo or redo | High | Verify reservation, responses, history and derived closure flag together | Pass |
| Loss of existing P2 data during migration | High | Load the retained P2 file and verify the migration backup byte for byte | Pass |
| Preview or history viewing modifying data | Medium | Compare event state and stored file contents before and after read-only operations | Pass |
| Invalid organizer input | Medium | Exercise invalid selections, event IDs and event statuses through the CLI | Pass |
| Regression of existing functionality | High | Run the complete automated test suite after implementation changes | Pass |

The detailed acceptance criteria are documented in `requirements-p3.md`, with individual test mappings in `traceability.csv`.

## Test data

- **Seed catalogue.** `src/main/resources/seed/rooms.json` (7 rooms) is used by the integration and acceptance tests. Expected results come from the examples in `Requirements.pdf`, for example capacity 6 with a whiteboard gives R01, R02, R04 and R06.
- **Sample datasets.** `sample-data/campusplan-sample.json` and `sample-data/campusplan-no-suggestion.json`, also bundled under `src/main/resources/seed/`.
- **Retained P2 file.** `sample-data/campusplan-p2.json`, a format version 2 file saved by the real application. The CR-01 and CR-02 migration, persistence and acceptance tests copy it into a temporary folder and work on the copy. Manual CR-02 acceptance testing also used a separate copy. The original sample and migration backup were verified to be byte-identical.
- **Inline data.** Unit and catalogue-validation tests build their rooms and JSON inside the test, so each case shows exactly the input it checks.
- **Fresh state.** Every test starts with no students and, for file tests, an empty JUnit temporary folder, so tests don't depend on each other or on the order they run in.

## Coverage

`./mvnw test` writes a JaCoCo report to `target/site/jacoco/index.html`. The P3 release reports are in `coverage/` and `reports/surefire.html`, generated with `./mvnw clean test surefire-report:report-only` on JDK 24 (Windows 11): 554 tests, 0 failures, 0 errors, 0 skipped. The figures below are from that run.

| Package | Line coverage | Branch coverage |
|---|---|---|
| `domain` | 97.0% | 91.0% |
| `application` | 98.5% | 89.7% |
| `application.scheduling` | 99.3% | 96.3% |
| `application.command` | 100% | 100% |
| `persistence` | 92.1% | 89.4% |
| `ui` | 98.0% | 91.6% |
| `com.campusplan` (`Main`) | 0% | 0% |

The whole application layer (all three packages) has 99.0% line coverage.

Uncovered code and why:

- **`Main`** only wires the layers together and reads `System.in`. Each piece it calls is tested directly (`JsonDataStore`, `CorruptDataPrompt`, `CampusPlanCli`, the sample files). The full start-up path is checked by the demo run.
- **I/O failure branches** in `JsonDataStore` and `JsonRoomRepository` (an `IOException` while reading a file that exists, or while renaming a file being set aside) need a failing disk to reach. The failed-save path that matters for AC-07.6 is tested.
- **Null-argument guards** in domain constructors, such as a null response map, a null availability list or a null field in `ReschedulingHistoryEntry`, are defensive; the CLI never passes null.
- **The two guards at the start of `SchedulingService.previewReplacement`** (event not SCHEDULED, no suggestion chosen) are defensive. The CLI only previews a suggestion it has just listed, and `suggestReplacements` has already rejected an event that is not SCHEDULED.
- **`delete` in the in-memory student, availability and event repositories** is only called when undoing a create. Undo of a create is tested over the real data file (`UndoRedoIntegrationTest`), not over these in-memory repositories.
- **`SeedLoader.NONE.load`** throws if called; the CLI never calls it, because `canLoad()` is false.
- **`AvailabilityService.remove`** includes a defensive check of the resulting availability before rejecting a removal that overlaps an accepted commitment. The branch where full availability remains after an overlapping removal is not exercised because normal interval subtraction removes coverage within that overlap.

## CR-02 regression results

| Test class | New tests |
|---|---:|
| `EventReschedulingTest` | 11 |
| `ReplacementSuggestionTest` | 14 |
| `ReplacementPreviewTest` | 25 |
| `ReschedulingPersistenceTest` | 9 |
| `CampusPlanCliReschedulingAcceptanceTest` | 16 |
| **Total** | **75** |

| Development milestone | Total tests | Result |
|---|---:|---|
| CR-01 integrated baseline | 479 | Pass |
| Rescheduling domain model | 490 | Pass |
| Replacement suggestions and closure integration | 504 | Pass |
| Replacement preview | 515 | Pass |
| Replacement confirmation | 523 | Pass |
| Replacement undo and redo | 529 | Pass |
| Persistence and migration | 538 | Pass |
| CLI acceptance and final CR-02 regression | 554 | Pass |

The final successful CR-02 regression run completed on 2026-12-08 at 20:41:15 with 554 tests, zero failures, zero errors and zero skipped tests.

During development, one full regression run reported an intermittent failure in `SchedulingPerformanceTest#nfr03SuggestionsFinishWithinTwoSeconds`, measuring 2486 ms against the existing 2000 ms threshold. The subsequent full run passed without changing the performance threshold or production implementation. The cause was not established, and the timing test remains enabled.

The initial CR-02 CLI acceptance test run also identified two incorrect expected error messages in the new tests. The assertions were corrected to match the actual rejection messages for draft and cancelled events. No production behaviour was changed, and the subsequent full suite passed.

Final integrated P3 test and coverage reports will be generated before release.