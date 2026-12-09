# CampusPlan Change-Impact Report: P3

This report records the impact of the two P3 change requests on the delivered P2 baseline. **CR-01: Room closures and affected events** (FR-09) and **CR-02: Explain and confirm a replacement plan** (FR-10). It compares the `p2` tag with `main` at commit `1b94a03` (pull requests [#14](https://github.com/wharfman/SENG300Project/pull/14) and [#16](https://github.com/wharfman/SENG300Project/pull/16)) and links each risk to the tests that cover it.

The week 7 analysis written before implementation is in `requirements-p3.md` sections 1 and 6, with the use cases, acceptance criteria, migration approach and ADRs. This report checks that analysis against what was actually built and tested.

## 1. Summary

| | CR-01 (FR-09) | CR-02 (FR-10) |
|---|---|---|
| **What the client asked for** | Record room closures, flag SCHEDULED events that overlap them as NEEDS_REPLAN, block new bookings and acceptances, and load P2 data files without edits. | Offer replacement plans for a scheduled event, preview the consequences, confirm atomically with revalidation, keep the old plan in read-only history, and undo the whole change. |
| **Implemented by** | Gavin Kyle, reviewed and approved by Matthew Hajas | Matthew Hajas, merged by Gavin Kyle |
| **Pull request** | #14, merged 7 Dec 2026 | #16 (issue #15), merged 8 Dec 2026 |
| **New classes** | `RoomClosures`, `ClosureRepository`, `InMemoryClosureRepository`, `ClosureService`, `RoomOpenRule` | `ReschedulingHistoryEntry`, `ReplacementPreview` |
| **New menu options** | 21 Add, 22 Remove, 23 List room closures | 24 Reschedule event, 25 View rescheduling history |
| **Data format** | Version 2 to version 3: `closures` list and an empty `history` list per event; backup before first migrated save | Fills the version 3 `history` list; no new version |
| **New automated tests** | 73 (479 in total after CR-01) | 75 (554 in total after CR-02) |
| **Decision record** | ADR-006 | ADR-007; ADR-003 revised |

## 2. Impact by layer

The layered architecture (ADR-001) kept each change inside the layer that owns it. No change crossed a layer boundary in the wrong direction: `domain` still depends on no other layer, and the CLI only calls application services.

| Layer | File | Change | CR |
|---|---|---|---|
| Domain | `domain/RoomClosures.java` (new) | One record per room holding its closure intervals. Rejects an exact duplicate; keeps overlapping intervals separately so each can be removed on its own. | CR-01 |
| Domain | `domain/ReschedulingHistoryEntry.java` (new) | Immutable previous room, interval and attendance responses. | CR-02 |
| Domain | `domain/Event.java` | Adds `history` and `reschedule`. A room-only change keeps responses; a date or time change resets them to PENDING. The old plan is appended to history. | CR-02 |
| Application | `application/ClosureService.java` (new) | Add, remove and list closures through `CommandHistory`, and report the events each closure affects. | CR-01 |
| Application | `application/scheduling/RoomOpenRule.java` (new) | A `RoomRule` (Strategy) that rejects a room closed at the candidate time. Added between `FeatureRule` and `RoomFreeRule`. | CR-01 |
| Application | `application/scheduling/Schedule.java` | The scheduling snapshot now carries closures (`closuresOverlapping`). | CR-01 |
| Application | `application/scheduling/SchedulingService.java` | Rejects ACCEPTED when the event's room is closed; derives NEEDS_REPLAN (`needsReplan`, `flaggedEvents`). Adds replacement suggestions, `previewReplacement` and `confirmReplacement`, evaluated on a snapshot that leaves out only the event being rescheduled. | CR-01, CR-02 |
| Application | `application/scheduling/ReplacementPreview.java` (new) | Read-only preview: old and proposed plan, eligible students, students losing eligibility and responses that would reset. | CR-02 |
| Persistence | `persistence/ClosureRepository.java`, `InMemoryClosureRepository.java` (new) | Repository interface and in-memory test version for closures. | CR-01 |
| Persistence | `persistence/JsonDataStore.java` | Reads versions 1 to 3, writes version 3, backs up a version 1 or 2 file once before the first save, validates closures and history entries. | CR-01, CR-02 |
| UI | `ui/CampusPlanCli.java` | Options 21 to 25; `SCHEDULED NEEDS_REPLAN` in the event list and a `Needs replan:` line in the event view. | CR-01, CR-02 |
| Wiring | `Main.java` | Creates `ClosureService` and passes closures to `SchedulingService`. | CR-01 |

Source size: 13 production files changed (about 1,400 lines added), 18 test files changed or added (about 3,300 lines).

### 2.1 What did not change

- **Event status.** No new status was added. NEEDS_REPLAN is derived from current closures every time it is shown and is never saved (ADR-006), so it cannot go stale after undo, redo or restart.
- **Existing reservations and commitments.** `RoomFreeRule` and `NoConflictRule` are unchanged, so a flagged event still holds its room and its accepted invitees' time until it is rescheduled or cancelled.
- **Ranking and the P2 rules.** Suggestion ranking, tie-breaks and the no-result counts are unchanged. Closures are one more room rule, so a closed room is counted as a room rejection.
- **Undo infrastructure.** CR-01 and CR-02 reuse `Command`, `CommandHistory` and `SaveRecordCommand` from FR-08. A replacement changes one event record (reservation, responses and history together), so no composite command was needed.
- **Menu numbers 0 to 20** keep their meaning, so the P2 acceptance tests and the P2 demo steps still work.

## 3. Interface and contract changes

| Contract | Before (P2) | After (P3) | Who is affected |
|---|---|---|---|
| `SchedulingService` constructor | Repositories and `CommandHistory` | Also takes the closure repository | `Main`, every test fixture that builds the service (`SchedulingFixtures`) |
| `SchedulingService.recordResponse` | Rejects ACCEPTED on availability or overlap | Also rejects ACCEPTED when the event's room is closed at its time; PENDING and DECLINED still allowed | CLI option 17 |
| `SchedulingService` new operations | | `closuresAffecting`, `needsReplan`, `flaggedEvents`, replacement suggestions, `previewReplacement`, `confirmReplacement` | CLI options 12, 13, 21 to 25 |
| `Event` | Reservation and responses | Adds an immutable `history` list and `reschedule` | Persistence, CLI view, undo |
| Data file | `formatVersion` 1 or 2 | `formatVersion` 3; older files load and are backed up as `<file>.v<N>-backup` before the first save | Anyone holding a P1 or P2 data file |
| `CampusPlanCli` constructor | Services and history | Also takes `ClosureService` | `Main`, the seven CLI acceptance test classes |

The constructor changes touched existing test fixtures. In the six P2 CLI and undo test classes, `git diff p2 main` shows only the new constructor arguments and imports, with no assertion changed. The only P2 assertions that changed are in `JsonDataStoreTest`, where two tests now expect a saved file to be `formatVersion` 3 instead of 2, as the migration requires.

## 4. Data and migration impact

| Situation | Result | Evidence |
|---|---|---|
| Open the retained P2 file (`sample-data/campusplan-p2.json`) | Loads without edits, keeps every ID and response, no closures, empty history. Opening alone writes nothing. | `JsonDataStoreMigrationTest#p2FileMigratesWithoutLosingData`, `#openingWithoutChangeWritesNothing` |
| First change after opening a P2 file | Original copied to `campusplan.json.v2-backup`, then saved as version 3. Backup made once. | `#firstSaveBacksUpOriginalOnce`; manual run on 9 Dec 2026 produced `demo.json.v2-backup` |
| A backup already exists | It is never replaced; the new one gets a timestamp. | `#existingBackupIsNeverReplaced` |
| Backup cannot be written | Nothing is saved and the change is rolled back. | `#failedBackupSavesNothing` |
| Damaged P2 file or a newer version | Refused through the corrupt-file prompt, file unchanged. | `#damagedP2FileIsRefusedUnchanged`, `#newerVersionIsRefused` |
| Seed data into an empty application | Not a migration, so no backup. | `#seedDataIsNotBackedUp` |
| Rescheduling an event from a migrated P2 file | Works, and history survives restart. | `ReschedulingPersistenceTest#migratedP2FileSupportsRescheduling`, `CampusPlanCliReschedulingAcceptanceTest#replacesFlaggedEventFromP2File` |

## 5. Risk-based regression analysis

Risks are scored likelihood x impact on a 1 to 3 scale, as in `plan.md` section 4. The higher the score, the more tests were aimed at it.

| # | Risk | L | I | Score | Tests that cover it | Result |
|---|---|---|---|---|---|---|
| R1 | Migration loses IDs or responses from a P2 file, or overwrites the original | 2 | 3 | 6 | `JsonDataStoreMigrationTest` (10), `CampusPlanCliClosureAcceptanceTest#copyP2File` scenarios | Pass |
| R2 | A failed replacement leaves a half-applied change (memory, file or history out of step) | 2 | 3 | 6 | `ReschedulingPersistenceTest#failedReplacementSaveChangesNothing`, `ReplacementPreviewTest#rejectsChangedOriginalEvent`, `#rejectsNewRoomClosure`, `#rejectsNewRoomReservation`, `#rejectsChangedPreviewConsequences` | Pass |
| R3 | Undo of a replacement loses responses or history | 2 | 3 | 6 | `ReplacementPreviewTest#undoAndRedoReplacement`, `#undoPreservesEarlierHistory`, `#undoRestoresFlaggedEvent`, `ReschedulingPersistenceTest#undoAndRedoSurviveRestart`, CLI `#undoRestoresOriginal`, `#redoRestoresReplacement` | Pass |
| R4 | Responses reset in the wrong case (room-only change resets, or time change keeps them) | 2 | 3 | 6 | `EventReschedulingTest` (11), `ReplacementPreviewTest#roomOnlyPreviewPreservesResponses`, `#timeChangeIdentifiesResponseResets`, CLI `#confirmsRoomOnlyReplacement`, `#confirmsTimeChange` | Pass |
| R5 | Replacement suggestions ignore other events' reservations or commitments, or count the event's own booking against itself | 2 | 2 | 4 | `ReplacementSuggestionTest` (14) | Pass |
| R6 | The new room rule changes P2 suggestion results when there are no closures | 1 | 3 | 3 | Full FR-04 and FR-05 suites unchanged; `SchedulingServiceClosureTest#nothingFlaggedWithoutClosures` | Pass |
| R7 | NEEDS_REPLAN wrong after remove, cancel, undo or restart | 2 | 2 | 4 | `SchedulingServiceClosureTest#removingLastClosureClearsFlag`, `#cancellingClearsFlag`, `#undoingCancelRestoresFlag`, `ClosureServiceTest#undoAndRedoAdd`, `#undoRemove`, CLI `#closuresSurviveRestart` | Pass |
| R8 | Closures block things they should not (adjacent time, other room, PENDING or DECLINED) | 2 | 2 | 4 | `#touchingOrOtherRoomClosuresDoNotFlag`, `#unrelatedClosuresDoNotBlockAcceptance`, `#closureAllowsOtherResponses`, `RoomOpenRuleTest` (9) | Pass |
| R9 | Discarding a preview changes saved data or enters undo history | 1 | 3 | 3 | `ReplacementPreviewTest#discardedPreviewChangesNothing`, `#previewIsReadOnly`, `#previewDoesNotEnterCommandHistory`, CLI `#discardsPreview`, `#blankSelectionChangesNothing` | Pass |
| R10 | Menu renumbering breaks the P2 workflow | 1 | 2 | 2 | All P2 CLI acceptance tests run unchanged against options 0 to 20 | Pass |
| R11 | Suggestion timing (brief NFR-03) gets slower with the extra rule | 1 | 2 | 2 | `SchedulingPerformanceTest#nfr03SuggestionsFinishWithinTwoSeconds` | Pass on 9 Dec; one slow run recorded on 8 Dec (KI-07 in `known_issues.csv`) |

### 5.1 Regression result

`./mvnw verify` on `main` at `1b94a03`, run on 9 December 2026 on Windows 11 with OpenJDK 21.0.13: **554 tests, 0 failures, 0 errors, 0 skipped**. That includes the 406 tests that existed at the `p2` tag, so the P1 and P2 behaviour is unchanged.

Line coverage from the same run (JaCoCo):

| Package | Line | Branch |
|---|---|---|
| `domain` | 97.0% | 91.0% |
| `application` | 98.5% | 89.7% |
| `application.command` | 100% | 100% |
| `application.scheduling` | 99.3% | 96.3% |
| `persistence` | 92.1% | 89.4% |
| `ui` | 98.0% | 91.6% |

`Main` (0%) only wires the layers together and is exercised by the manual runs.

### 5.2 Manual acceptance check

On 9 December 2026 a copy of `sample-data/campusplan-p2.json` was opened with `./mvnw -q compile exec:java -Dexec.args="<copy>"` and the following were confirmed: the event list before the change; closing R01 on 2026-11-02 14:00-16:00 named E001 as needing a replan; the list showed `SCHEDULED NEEDS_REPLAN`; option 23 listed the closure with E001; option 24 offered five alternatives with eligible and ineligible names; a preview discarded with `NO` changed nothing; a confirmed room-only move to R04 kept every response; option 25 showed the old R01 plan and responses; undo and redo restored and reapplied the replacement; a `.v2-backup` file was created. A second run on a fresh file with the first sample dataset confirmed the P2 workflow (duplicate email rejected, suggestions, scheduling, a rejected acceptance for an unavailable student, roster export, cancel with confirmation declined, and the data present after restart).

## 6. Documentation impact

| Document | Updated by | Change |
|---|---|---|
| `requirements-p3.md` / `.pdf` | CR-01, CR-02 | Change-impact analysis, UC-14 to UC-18, AC-14 to AC-18, migration and persistence approach, ADR-006, ADR-007 |
| `design.md` / `.pdf` | CR-01, CR-02 | Class diagram, contracts, ADR-003 revised (composite command not needed), ADR-006, ADR-007 |
| `pattern_catalogue.md` / `.pdf` | CR-02 | Strategy rules reused for replacements; Command reused for an atomic replacement |
| `README.md` | CR-01, CR-02 | Options 21 to 25, format version 3, backups, known limitations |
| `traceability.csv` | CR-01, CR-02, FR-11 | FR-09 and FR-10 rows; FR-11 rows for this handover |
| `test-strategy.md` | CR-01, CR-02 | P3 risk-based testing and regression results |
| `user_guide.pdf`, `known_issues.csv`, `final_retrospective.pdf`, this report | FR-11 | Final handover documents |

## 7. Residual impact

The open items that come out of this analysis are recorded in `known_issues.csv`: no organizer-facing way to edit a closure (KI-05), the stale-preview rule that asks for a new preview even when the change would still be valid (KI-04), team NFR tests that are still not automated (KI-08, KI-09), and the partial roster file that a failed export can leave (KI-06). None of them affects stored data.
