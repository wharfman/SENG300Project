# CampusPlan Project Plan

## 1. Team, roles and working agreement

Team members: Ethan Bryant, Gavin Kyle, Matthew Hajas, Omar Almishri.

### 1.1 Roles per iteration

The brief requires coordination and release duties to rotate between iterations. Each member owns at least one feature through implementation, tests and integration, and reviews at least one teammate pull request per iteration. P1 roles record who did the work; P2 and P3 roles are the plan. Feature owners show who delivered each P1 and P2 feature and who owns each P3 feature; changes are recorded in section 6.3.

| Role | P1 (weeks 1-3) | P2 (weeks 4-6) | P3 (weeks 7-9) |
|---|---|---|---|
| Coordinator (meetings, issue board, TA contact) | Gavin Kyle | Ethan Bryant | Matthew Hajas |
| Release manager (tag, `release.txt`, zip, demo video) | Omar Almishri | Matthew Hajas | Matthew Hajas |
| Requirements and traceability owner | Gavin Kyle | Omar Almishri | Gavin Kyle |

| Feature ownership | Owner | Reviewer |
|---|---|---|
| FR-01 Students and room catalogue | Gavin Kyle | Omar Almishri |
| FR-02 Availability and draft events | Omar Almishri | Gavin Kyle |
| FR-03 Storage and sample data | Omar Almishri | Gavin Kyle |
| FR-04 Suggestions (Strategy rules) | Gavin Kyle | Omar Almishri |
| FR-05 Confirm and cancel | Gavin Kyle | Ethan Bryant |
| FR-06 Responses | Matthew Hajas | Gavin Kyle |
| FR-07 Event lists and roster CSV | Matthew Hajas | Gavin Kyle |
| FR-08 Undo/redo (Command) | Omar Almishri | Gavin Kyle |
| FR-09 CR-01 Closures and migration | Omar Almishri | Matthew Hajas |
| FR-10 CR-02 Replacement plans | Gavin Kyle | Omar Almishri |
| FR-11 Final integration, user guide | All, led by the P3 release manager | - |

### 1.2 Working agreement

- **Communication.** The team uses one group chat for day-to-day questions and a weekly meeting with notes in the repository (decisions and action items). Blockers are raised in the chat the same day and reported to the TA within two teaching days if unresolved.
- **Issues.** Every feature and defect is a GitHub issue with acceptance criteria and an owner. Issues move through To do, In progress, In review and Done.
- **Branches and pull requests.** One feature branch per issue (`feat/FR-xx-...`, `fix/...`, `docs/...`). Every change goes through a pull request that links the issue, summarizes the change and its design impact, and includes the `./mvnw test` command and result. `main` is protected against direct pushes.
- **Code review.** At least one teammate other than the author approves each pull request. The reviewer checks correctness, requirement coverage, architecture (layer rules in `design.md`), tests and readability, and writes specific comments or a short approval rationale. The author fixes blocking comments before merge. An AI review never replaces the human approval.
- **Integration.** Pull requests are kept small (one feature slice). Before merging, the author rebases on `main` and runs the full suite. Shared contracts in `design.md` section 2 change only through a pull request that every member reviews.
- **AI use.** Each member records their own AI use in `attribution.md` (date, tool, task, prompt summary, output used, files, changes, verification) and links it in the pull request. Each member must be able to explain every line they submit.
- **Conflict resolution.** Technical disagreements are settled by a written comparison in the issue (options, trade-offs), then a vote. Ties go to the feature owner. Unresolved process or contribution problems go to the TA, and contribution disputes go privately to the instructor.
- **Worklogs.** Each member updates their private `worklog.csv` weekly (date, task_id, contribution, evidence_link, minutes, outcome).

## 2. Backlog

Priority follows the brief: every baseline FR and both change requests are mandatory, so priority sets the order of work, not whether it is done. **Must (P1)** is the first vertical slice. **Must (P2)** is the baseline. **Must (P3)** is the change requests and hardening.

### 2.1 Functional requirements

| ID | Release | Priority | Summary | Acceptance criteria (measurable) | Status |
|---|---|---|---|---|---|
| FR-01 | P1 | Must (P1) | Create, edit, view and search students; list and filter rooms | AC-02.1 to AC-02.23 and AC-03.1 to AC-03.12 in `Requirements.pdf`. Duplicate emails are rejected ignoring case and spaces. Filtering for capacity 6 with a whiteboard gives R01, R02, R04 and R06. | Done |
| FR-02 | P1 | Must (P1) | Enter and update availability; create, edit and view draft events | AC-04.1 to AC-04.15 and AC-05.1 to AC-05.15, AC-06.1 to AC-06.11. Intervals are on 30-minute boundaries within 08:00-22:00, merged, half-open. Drafts enforce title 1-100, 2-20 distinct invitees, window 1-7 days, duration 30-180 in 30-minute steps, and minimum attendance from 2 to the invitee count. | Done |
| FR-03 | P1 | Must (P1) | Save and reload all data, missing and corrupt storage, sample data | AC-01.1 to AC-01.18 and AC-07.1 to AC-07.8. IDs survive restart. A corrupt file is never overwritten. A failed save keeps the previous file. Two sample datasets: one with a valid suggestion, one with none. | Done |
| FR-04 | P2 | Must (P2) | Top five explained scheduling suggestions | Each brief section 3 acceptance example passes as a JUnit test: five of six eligible with minimum 4 returns that candidate with the reason for the sixth; minimum 6 excludes it; a room for 5 is excluded for 6 invitees; adjacent 13:00-14:00 and 14:00-15:00 are allowed; an overlapping ACCEPTED commitment excludes the student; ties follow the published order the same way in 10 of 10 runs. The no-result case shows separate room and attendance rejection counts. | Done |
| FR-05 | P2 | Must (P2) | Confirm a suggestion with revalidation; cancel with confirmation | A stale suggestion (room taken after the suggestion was shown) is rejected and the stored data is unchanged. Confirming sets SCHEDULED and reserves the room. Cancel asks for confirmation; declining changes nothing; cancelling keeps the record and responses and frees the room; a cancelled event cannot be scheduled again. | Done |
| FR-06 | P2 | Must (P2) | Record PENDING, ACCEPTED and DECLINED responses | ACCEPTED is rejected without full availability or with an overlapping ACCEPTED event. DECLINED and PENDING release a commitment. An availability edit that would invalidate an ACCEPTED response is rejected and names the affected events. Responses and eligible counts are shown separately. | Done |
| FR-07 | P2 | Must (P2) | List events by date and status; roster CSV export | The list is filterable by date and status. The export writes UTF-8 CSV with header `student_id,name,email,response`. A name containing a comma, a quote or a line break round-trips through a CSV parser. | Done |
| FR-08 | P2 | Must (P2) | Undo and redo | 20 successive operations can be undone, then redone. A new mutation after undo clears redo. Failed operations and exports are not recorded. Undoing a confirmation restores DRAFT and frees the room. Saving after undo persists the restored state. | Done |
| FR-09 | P3 | Must (P3) | CR-01 room closures and affected events | Duplicate closures are rejected; overlapping closures behave as their union; removing a closure works. SCHEDULED events overlapping a closure show NEEDS_REPLAN while keeping SCHEDULED status, and the flag clears when the last closure is removed. A retained P2 file loads without edits, keeping all IDs and responses, and is backed up before the first migrated save. | Done (#14) |
| FR-10 | P3 | Must (P3) | CR-02 preview and confirm replacement plans | Alternatives use the original constraints, exclude the current room and time, and ignore only this event's own reservation. The preview lists the old and new plan, students losing eligibility and responses that would reset. A date or time change resets responses to PENDING; a room-only change keeps them. Cancelling the preview or failing revalidation changes nothing. Undo restores the whole previous plan and history. | Done (#15, #16) |
| FR-11 | P3 | Must (P3) | Integrated release, clear errors, user guide, repeatable build | A fresh clone builds and passes all tests with `./mvnw verify`. `user_guide.pdf` covers every menu option. `known_issues.csv` lists remaining defects with severity. | Done (`docs/P3-handover`) |

### 2.2 Non-functional requirements (brief)

The brief's NFR IDs are the course's. `Requirements.pdf` refines them into the team's NFR-01 to NFR-14; the last column shows where each brief NFR is covered.

| Brief ID | Release | Priority | Requirement | Acceptance criteria (measurable) | Team NFRs | Status |
|---|---|---|---|---|---|---|
| NFR-01 | P1 | Must | Build and tests run from a clean clone with the documented Maven Wrapper commands | Two members clone into an empty folder with only JDK 21 installed and run `./mvnw test` (`mvnw.cmd test` on Windows): 0 failures, done before each release tag | Team NFR-08, NFR-13 | Partial: passes on Windows 11 with JDK 21; fresh-clone check before tagging |
| NFR-02 | P1 | Must | Invalid mutations preserve existing records and reservations | Every rejection test compares stored data before and after (100% of rejection cases in `Requirements.pdf` section 2) | Team NFR-01, NFR-02 | Pass for P1 operations |
| NFR-03 | P2 | Must | Suggestions for 20 invitees, 20 rooms, a 7-day window and 100 existing events finish within 2 seconds | A JUnit timing test over a generated dataset, 10 runs, every run under 2 s on the documented test machine (startup excluded) | Team NFR-07 | Pass: `SchedulingPerformanceTest`, 10 of 10 runs under 2 s (Windows 11) |
| NFR-04 | P1 | Must | Application operations can be tested without the UI | All service tests run without the CLI; domain and application line coverage at least 80% | Team NFR-11, NFR-12 | Pass at P2: domain 98.4%, application 99.2% (including `application.scheduling` and `application.command`) |
| NFR-05 | P1 | Must | Data survives a normal restart; a failed save reports an error without discarding the previous valid file | `JsonDataStoreTest#roundTripsAllData`, `#failedSaveKeepsPreviousFile`, `#interruptedSaveLoadsLastCompleteSave`; `CampusPlanCliPlanningAcceptanceTest#demoSliceSurvivesRestart` | Team NFR-03, NFR-09 | Pass |

Team NFRs not covered by a brief ID (usability and output quality): NFR-04 first-time users, NFR-05 short error messages, NFR-06 the CLI never crashes, NFR-10 repeatable output, NFR-14 no network and fictional data. These are scheduled in P2 (see section 3).

## 3. Schedule

Project launch: Monday 5 October 2026. Releases: P1 due 24 October, P2 due 16 November, P3 due 9 December 2026, each at 11:59 PM.

| Week | Dates | Work | Owner(s) | Done when |
|---|---|---|---|---|
| 1 | 5-11 Oct | Team agreement, client Q&A (at least 5 questions), backlog, repository and build skeleton | Gavin Kyle, all | Repository and build skeleton on `main`; `./mvnw test` passes |
| 2 | 12-18 Oct | Use cases and acceptance criteria (`Requirements.pdf`), interface contracts, diagrams, first three ADRs, risks | Gavin Kyle (requirements), Omar Almishri (design) | `requirements.pdf` and `design.md` drafted |
| 3 | 19-24 Oct | FR-01 to FR-03 vertical slice, sample data, traceability, test report, retrospective, P1 demo video | Gavin Kyle FR-01 and docs, Omar Almishri FR-02, FR-03 and release | All P1 tests pass, tag `p1`, `p1.zip` and `p1_demo.mp4` submitted |
| 4 | 26 Oct-1 Nov | Act on P1 feedback; scheduling rules (Strategy) and `SchedulingService.suggest` | Ethan Bryant FR-04, Omar Almishri P1 fixes | Rule classes unit-tested |
| 5 | 2-8 Nov | FR-04 ranking and explanations, FR-05 confirm and cancel, FR-06 responses, `CommandHistory` | Ethan Bryant FR-04 and FR-06, Matthew Hajas FR-05, Gavin Kyle `CommandHistory` | Brief section 3 acceptance table passes as tests |
| 6 | 9-16 Nov | FR-07 lists and CSV, FR-08 undo/redo across all mutations, NFR-03 timing test, full regression, `pattern_catalogue.pdf`, `changelog.md`, P2 demo, retain a P2 JSON sample | Matthew Hajas FR-07 and release, Gavin Kyle FR-08 | All P2 tests pass, tag `p2`, `p2.zip` and `p2_demo.mp4` submitted |
| 7 | 17-23 Nov | Change-impact analysis for CR-01 and CR-02, revised acceptance criteria, migration approach, updated ADR | Matthew Hajas (coordinator), all | Week 7 documents submitted |
| 8 | 24-30 Nov | FR-09 closures and P2 file migration; FR-10 preview, confirm and undo; regression | Omar Almishri FR-09, Ethan Bryant FR-10 | Migration and failed-reschedule rollback tests pass |
| 9 | 1-9 Dec | Acceptance testing, user guide, known issues, final retrospective, group and individual demos | Ethan Bryant (release), all | Tag `p3`, `p3.zip` and all videos submitted |

## 4. Risks

Scores are 1 (low) to 3 (high). The top five are ordered by likelihood times impact.

| # | Risk | Likelihood | Impact | Mitigation | Owner |
|---|---|---|---|---|---|
| R1 | Scheduling rules (FR-04 to FR-06) are misread: tie-break order, half-open boundaries, room failures counted first, ACCEPTED conflicts | 3 | 3 | Turn every brief section 3 example into a JUnit test before coding. Use one rule class per check (Strategy) so each boundary is tested on its own. Ask the TA about anything unclear and record the answer in the issue. | Ethan Bryant |
| R2 | Undo/redo misses an operation or restores only part of a multi-record change (event plus reservation) | 2 | 3 | Every mutation goes through `CommandHistory` (contract in `design.md` 2.4). Use a composite command for multi-record actions. Add a test per mutation type, plus undo after scheduling. | Gavin Kyle |
| R3 | P3 cannot load P2 files or loses responses during migration | 2 | 3 | `formatVersion` is in the file from P1. Keep the P2 sample file in the repository at the `p2` tag. Write a migration test from that exact file before changing the format. | Omar Almishri |
| R4 | Integration conflicts and late merges near deadlines (P1 work was merged in the last days) | 3 | 2 | Small pull requests merged at least twice a week. Shared contracts change only by reviewed pull request. A feature freeze two days before each release. | Coordinator of the iteration |
| R5 | Environment differences break the build for someone (P1: a member's default JDK was 17, but the project needs 21) | 2 | 2 | README states JDK 21 and how to set `JAVA_HOME`. Two members run the fresh-clone check before every tag. Dependency versions are pinned in `pom.xml`. | Release manager of the iteration |

Other risks being watched: AI-generated code that a member cannot explain at the individual demo (mitigation: author explains each pull request in its description and in review); the documentation drifting from the code (mitigation: the traceability owner updates `traceability.csv` in the same pull request as the code).

## 5. Dependencies

### 5.1 Between requirements

```mermaid
flowchart LR
    FR01[FR-01 Students and rooms] --> FR02[FR-02 Availability and drafts]
    FR01 --> FR03[FR-03 Storage]
    FR02 --> FR03
    FR02 --> FR04[FR-04 Suggestions]
    FR03 --> FR04
    FR04 --> FR05[FR-05 Confirm and cancel]
    FR05 --> FR06[FR-06 Responses]
    FR05 --> FR07[FR-07 Lists and roster CSV]
    FR06 --> FR07
    FR05 --> FR08[FR-08 Undo/redo]
    FR06 --> FR08
    FR05 --> FR09[FR-09 CR-01 Closures]
    FR03 --> FR09
    FR09 --> FR10[FR-10 CR-02 Replacement plans]
    FR08 --> FR10
    FR10 --> FR11[FR-11 Final release]
```

- **FR-04** needs availability and drafts (FR-02) and the stored data (FR-03).
- **FR-05** needs FR-04's `Suggestion` type, and adds the room and time fields to `Event` (data format version 2).
- **FR-08** must wrap every mutation, so it is integrated after FR-05 and FR-06 exist. The `Command` contract is fixed in week 4 so they can be written to fit it.
- **FR-09** needs the P2 data format frozen at the `p2` tag. FR-10 reuses FR-04's rules (adding a closure rule) and FR-08's history.

### 5.2 External

| Dependency | Version | Used for |
|---|---|---|
| JDK | 21 | Language level (`maven.compiler.release` 21) |
| Maven Wrapper | Maven 3.10.0 | Build without a local Maven install |
| Jackson Databind | 2.18.2 | JSON reading and writing |
| JUnit Jupiter | 5.11.4 | Tests |
| JaCoCo | 0.8.12 | Coverage report |

## 6. Retrospectives

### 6.1 P1 retrospective

Written by Omar Almishri on 26 October 2026 from the repository history, at the P1 release. The whole team reviews it at the first P2 meeting and records any changes in section 6.3.

**What happened in P1**

- The repository was created on 20 October. FR-01 was merged on 25 October, and FR-02 and FR-03 were implemented on 26 October, after the 24 October due date.
- Checking the code against `requirements.pdf` late in P1 found ten acceptance criteria the code did not yet meet. All were fixed before release, and one requirement (reset to sample data) was removed because it contradicted the brief.
- One defect was found only by running the real application: piped input starting with a byte-order mark shifted every menu answer. It was fixed with a regression test.
- A member's default JDK was 17, while the project needs 21.
- The client clarification questions were written at the end of P1 and have not been answered yet.
- Work was not tracked in GitHub issues, so the `issue` column of `traceability.csv` is empty.

| What went well | What did not go well | Action for P2 | Owner | Due |
|---|---|---|---|---|
| The layered design let FR-02 and FR-03 be built and tested without changing FR-01 code. 208 tests pass from a clean clone; domain and application coverage is above 96%. | Most P1 work happened in the last days, after the due date. | Start FR-04 in week 4 and merge small pull requests at least twice a week, with a feature freeze two days before the P2 deadline. | Ethan Bryant (P2 coordinator) | 1 Nov |
| Writing `requirements.pdf` with numbered acceptance criteria made it possible to check the code against every one and to build `traceability.csv` from real tests. | The code was only compared with the requirements at the end, so ten gaps were found late. | Each pull request lists the AC numbers it covers and updates `traceability.csv` in the same pull request. | Omar Almishri (P2 traceability owner) | Every P2 pull request |
| Running the real application, not only the tests, found a defect the tests missed. | P1 implementation work was not spread across all four members. | Every member owns at least one P2 feature (FR-04 to FR-08) and reviews at least one pull request in week 4. | All | 8 Nov |
| | The client questions were not asked during P1. | Ask the eight questions in `clarifications.md` and record the answers there. | Ethan Bryant | 1 Nov |
| | No GitHub issues; environment differences (JDK 17 vs 21). | Create an issue per FR with its acceptance criteria and fill the `issue` column; two members run the fresh-clone build before each tag. | Matthew Hajas (P2 release manager) | 1 Nov |

### 6.2 P2 retrospective

Written on 30 November 2026 from the repository history and test results, at the P2 release.

**What happened in P2**

- FR-04 and FR-05 were merged on 22 and 23 November (pull requests #6 and #7), FR-07 on 28 November (#9), and FR-06 and FR-08 on 29 November (#11 and #12). All five were merged after the planned 16 November due date.
- FR-04, FR-05 and FR-08 were reassigned during P2 (section 6.3). Gavin Kyle delivered FR-04 and FR-05, Matthew Hajas FR-06 and FR-07, and Omar Almishri FR-08.
- Only FR-06 and FR-07 had GitHub issues (#10 and #8). FR-04, FR-05 and FR-08 were tracked through their pull requests only.
- Every pull request was merged by Gavin Kyle.
- FR-06 and FR-08 were built at the same time on separate branches, and FR-08 had to resolve conflicts with FR-06 in five classes when it merged `main` (commit `8b09885`).
- The Command and Strategy patterns were built as designed in P1, except the composite command, which no P2 action needed (`design.md` 3.1).
- The test suite grew from 208 tests at P1 to 406, with 0 failures. `traceability.csv` has 28 rows for FR-04, 21 for FR-05, 42 for FR-06, 31 for FR-07 and 34 for FR-08.

| What went well | What did not go well | Action for P3 | Owner | Due |
|---|---|---|---|---|
| The Strategy rules from FR-04 (Gavin Kyle) were reused unchanged by FR-05 revalidation (Gavin Kyle) and FR-06 accepting (Matthew Hajas), so the three features always agree on who can attend. | All five P2 features were merged one to two weeks after the planned due date, and three of them (FR-06, FR-07, FR-08) in the last two days. | Merge each P3 feature in small pull requests as it is built, with a feature freeze on 7 December. | Matthew Hajas | 7 Dec |
| FR-08 (Omar Almishri) routed every change through `CommandHistory`, so the P1 student, availability and event operations became undoable without changing their rules. | FR-06 and FR-08 changed the same services at the same time, and the conflicts were only found when FR-08 merged `main` on the last day. | Announce changes to a shared service in the group chat before starting, and merge `main` into the feature branch at least every two days. | Omar Almishri | Every P3 pull request |
| FR-06 and FR-07 (Matthew Hajas) were tracked as GitHub issues #10 and #8, with their acceptance criteria and an ADR each (ADR-004, ADR-005). | FR-04, FR-05 (Gavin Kyle) and FR-08 (Omar Almishri) had no GitHub issue, so traceability and the changelog link pull requests instead. | Create an issue for FR-09, FR-10 and FR-11 before starting them, and link it in every commit and pull request. | Matthew Hajas | 2 Dec |
| Every feature came with Given/When/Then tests at unit, integration and CLI level, and the suite grew to 406 tests with 0 failures. FR-04 and FR-05 (Gavin Kyle) were also checked by breaking the code on purpose to confirm the tests catch it. | Team NFR tests planned for P2 (NFR-05, NFR-06, NFR-10) were not written, and the brief NFR-03 timing test was only added at the release (Gavin Kyle). | Write the remaining NFR tests early in P3 (D1 and D3 below). | Gavin Kyle | 5 Dec |
| | Owners in the written plan changed three times during P2 (FR-04, FR-05, FR-08) and the plan was only updated afterwards. | Record any change of owner in section 6.3 on the day it happens. | Matthew Hajas | Ongoing |

**Remaining defects and gaps at the P2 release**

No failing tests or known functional defects. These are the known gaps, by severity:

| # | Defect or gap | Severity | Plan |
|---|---|---|---|
| D1 | Team NFR-05 (one `Error:` line of at most 120 characters), NFR-06 (no crash on 1,000 random inputs) and NFR-10 (same output in 10 runs for a whole session) have no automated test yet. FR-04's 10 repeated searches cover NFR-10 for suggestions only. | Medium | Add the three tests in P3 week 9, with FR-11 hardening. |
| D2 | Team NFR-03 manual kill test (20 kills during saves) and NFR-04 usability sessions with five users have not been run. | Medium | Run both during P3 acceptance testing and record the results in the repository. |
| D3 | Team NFR-07 (200 students, 2,000 intervals, 100 events, 95% of actions under 1 second) has no timing test. Only the brief NFR-03 suggestion timing is tested. | Low | Add a scripted timing test in P3. |
| D4 | A roster export that fails after the file has been created can leave a partial CSV file (ADR-004). Stored data is never affected. | Low | Write to a temporary file and move it into place, as the data file does. |
| D5 | ADR-003 says a `CompositeCommand` groups multi-record actions, but it was not built (`design.md` 3.1 explains why). | Low (documentation) | Update ADR-003, or build it with CR-02 in P3. |
| D6 | Fresh-clone build with only JDK 21 (team NFR-13) has not been recorded for P2. | Medium | Two members run it before tagging `p2`. |

**P3 plan**

P3 is due 9 December 2026. The work is split equally between Gavin Kyle, Matthew Hajas and Omar Almishri, three items each.

| Work | Owner | Done when | Due |
|---|---|---|---|
| Change-impact analysis for CR-01 and CR-02, revised acceptance criteria, issues for FR-09 to FR-11 | Matthew Hajas | Documents in the repository and issues created | 2 Dec |
| FR-09 room closures and the NEEDS_REPLAN flag | Omar Almishri | Duplicate, overlapping and removed closure tests pass; the flag clears when the last closure is removed | 5 Dec |
| Migration of P2 data files, with a backup before the first migrated save; updated ADR | Omar Almishri | `sample-data/campusplan-p2.json` loads unchanged with all IDs and responses, and the backup test passes | 5 Dec |
| FR-10 replacement plan preview, confirm and undo | Gavin Kyle | Preview, response reset, failed-reschedule rollback and undo tests pass | 7 Dec |
| D1 and D3: team NFR-05, NFR-06, NFR-07 and NFR-10 tests | Gavin Kyle | Tests added and passing | 5 Dec |
| D4 and D5: roster export through a temporary file; ADR-003 updated for the composite command | Omar Almishri | Export test passes; ADR-003 matches the code | 7 Dec |
| D2: manual kill test (team NFR-03) and usability sessions (team NFR-04), with results in the repository | Matthew Hajas | Results recorded | 8 Dec |
| User guide (`user_guide.pdf`) covering every menu option | Gavin Kyle | Reviewed by one other member | 8 Dec |
| `known_issues.csv`, final retrospective, tag `p3`, `p3.zip` | Matthew Hajas | All submitted | 9 Dec |
| Group and individual demos | All | Videos submitted | 9 Dec |

### 6.3 Plan updates after P1

Changes agreed at the first P2 meeting are recorded here with the date.

- **22 November 2026:** FR-04 (suggestions) reassigned from Ethan Bryant to Gavin Kyle.
- **23 November 2026:** FR-05 (confirm and cancel) reassigned from Matthew Hajas to Gavin Kyle.
- **29 November 2026:** FR-06 (responses) delivered by Matthew Hajas instead of Ethan Bryant (issue #10).
- **29 November 2026:** FR-08 (undo and redo) reassigned from Gavin Kyle to Omar Almishri, with Gavin Kyle as reviewer.
- **30 November 2026:** P3 work split equally between Gavin Kyle, Matthew Hajas and Omar Almishri (section 6.2). FR-10 reassigned from Ethan Bryant to Gavin Kyle, and the P3 release manager role from Ethan Bryant to Matthew Hajas.
- **7 December 2026:** FR-09 (CR-01 closures and P2 migration) delivered by Gavin Kyle instead of Omar Almishri, with Matthew Hajas as reviewer (pull request #14). The CR-01 change-impact analysis was written with it.
- **8 December 2026:** FR-10 (CR-02 replacement plans) delivered by Matthew Hajas instead of Gavin Kyle (issue #15, pull request #16), together with the CR-02 change-impact analysis and the ADR-003 update (D5).
- **9 December 2026:** FR-11 handover documents reassigned to Omar Almishri in the group chat: `user_guide.pdf` (from Gavin Kyle), `known_issues.csv` and the final retrospective (from Matthew Hajas), and a new `change_impact.pdf` combining both change requests. D1 to D4 were not done in P3 and are recorded in `known_issues.csv` (KI-06, KI-08 to KI-10).
