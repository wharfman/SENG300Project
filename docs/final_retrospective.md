# CampusPlan Final Retrospective

Team: Ethan Bryant, Gavin Kyle, Matthew Hajas, Omar Almishri.

Written by Omar Almishri on 9 December 2026, at the P3 release, from the repository history, the pull requests and issues on GitHub, the test results and the earlier retrospectives in `plan.md` section 6. It looks back over the whole project (P1 to P3), checks the actions the team agreed at P2, and records what we would keep and change on the next project. Facts about who did what come from commits and pull requests. They describe the work, not the people.

## 1. The project in numbers

| | P1 (24 Oct) | P2 (30 Nov) | P3 (9 Dec) |
|---|---|---|---|
| Features delivered | FR-01 to FR-03 | FR-04 to FR-08 | FR-09 (CR-01), FR-10 (CR-02), FR-11 |
| Automated tests (all passing) | 208 | 406 | 554 |
| Line coverage, domain / application | 98.2% / 96.8% | 98.4% / 99.2% | 97.0% / 98.5% to 100% by package |
| Merged pull requests | #1 to #5 | #6, #7, #9, #11, #12, #13 | #14, #16 |
| Design patterns in code | Repository | Strategy (scheduling rules), Command (undo/redo) | Both reused for both change requests |
| ADRs | ADR-001 to ADR-003 | ADR-004, ADR-005 | ADR-006, ADR-007; ADR-003 revised |

## 2. What happened in P3

- The P3 work was split on 30 November between Gavin Kyle, Matthew Hajas and Omar Almishri, three items each (`plan.md` 6.2). FR-10 and the P3 release manager role were moved from Ethan Bryant on the same day.
- The week 7 deliverables (change-impact analysis, revised acceptance criteria, migration approach and updated ADR), due in week 7 (17 to 23 November), were committed with the implementations: CR-01's on 7 December and CR-02's on 8 December.
- **CR-01 (FR-09)** was built by Gavin Kyle, not by its planned owner Omar Almishri, and merged on 7 December (#14) after a recorded review and approval by Matthew Hajas, who re-ran the suite (479 tests) and checked a byte-identical migration backup.
- **CR-02 (FR-10)** was built by Matthew Hajas, not by its planned owner Gavin Kyle, tracked as issue #15, and merged by Gavin Kyle on 8 December (#16). GitHub shows no approving review on #16.
- **FR-11 handover documents** (`user_guide.pdf`, `change_impact.pdf`, `known_issues.csv` and this retrospective) were written by Omar Almishri on 9 December, taking over the user guide from Gavin Kyle and the known issues and retrospective from Matthew Hajas, as agreed in the group chat that day.
- CR-02 was started from `main` after CR-01 was merged, so the two change requests did not conflict, unlike FR-06 and FR-08 in P2.
- The full suite passed on `main` with 554 tests, 0 failures, 0 errors and 0 skipped on 9 December. One slow run of the suggestion timing test (2486 ms against 2000 ms) was seen on 8 December and did not repeat (KI-07).

## 3. Did we do what we agreed at P2?

| P2 action | Owner | Due | Result |
|---|---|---|---|
| Merge each P3 feature in small pull requests as it is built, with a feature freeze on 7 December | Matthew Hajas | 7 Dec | **Partly.** Each change request was split into small commits (9 for CR-01, 11 for CR-02), but each arrived as one pull request at the end, and CR-02 merged a day after the freeze. |
| Announce changes to a shared service before starting, and merge `main` into the feature branch at least every two days | Omar Almishri | Every P3 pull request | **Done in effect.** CR-01 and CR-02 were built one after the other, and CR-02 branched from the merged CR-01 baseline, so there were no merge conflicts in `SchedulingService` or `JsonDataStore`. |
| Create an issue for FR-09, FR-10 and FR-11 before starting them | Matthew Hajas | 2 Dec | **Partly.** Issue #15 was created for FR-10 on 8 December. FR-09 and FR-11 have no issue and are tracked through pull request #14 and the `docs/P3-handover` branch. |
| Write the remaining NFR tests early in P3 (D1, D3) | Gavin Kyle | 5 Dec | **Not done.** Recorded as KI-08 and KI-09. |
| Record any change of owner in `plan.md` 6.3 on the day it happens | Matthew Hajas | Ongoing | **Late.** The P3 owner changes were recorded at the release, in the same branch as this document. |
| D2: manual kill test and usability sessions | Matthew Hajas | 8 Dec | **Not done.** KI-10. |
| D4: roster export through a temporary file | Omar Almishri | 7 Dec | **Not done.** KI-06. Low severity; stored data is never affected. |
| D5: ADR-003 matches the code | Omar Almishri | 7 Dec | **Done**, by Matthew Hajas with CR-02 (ADR-003 now explains why no composite command is needed). |

## 4. What went well

| What went well | Evidence | Keep doing it because |
|---|---|---|
| The architecture absorbed both change requests. Closures became one more Strategy rule (`RoomOpenRule`), and a replacement became one more `SaveRecordCommand`, with no change to ranking or undo code. | `change_impact.md` section 2; no P1 or P2 assertion changed except the expected format version | Paying for clean layers and patterns in P1 and P2 made P3 cheap. |
| Deriving NEEDS_REPLAN instead of storing it removed a whole class of bugs after undo, redo and restart. | ADR-006; `SchedulingServiceClosureTest` | Derived state can't go stale. |
| Migration was tested on the real retained P2 file before anything else, and a copy is always used, so the original stays unchanged. | `JsonDataStoreMigrationTest`, `campusplan-p2.json` unchanged since the `p2` tag | Testing against real old data catches what invented fixtures miss. |
| Risk-based testing: each regression risk in the change-impact analysis has named tests, and failed confirmation and failed saves are tested to change nothing. | `requirements-p3.md` 1.3 and 6.3; `test-strategy.md` | Marks and confidence come from the risky paths, not the line count. |
| Reviews that re-ran the work. The CR-01 review re-ran all tests and compared SHA-256 hashes of the backup and the original. | PR #14 review; `attribution.md` 1.4 | A review that runs the code finds what reading misses. |
| AI use was disclosed per task with verification evidence for every member who used it. | `attribution.md` | It kept every member able to explain their own code. |

## 5. What did not go well

| What did not go well | Effect | Cause |
|---|---|---|
| Every release was late against its own plan: P1 features after the due date, all P2 features one to two weeks late, and the P3 week 7 documents two weeks late. | Integration, documentation and demos were squeezed into the last two days of each release. | Work started late in each iteration, and there were no mid-iteration check-ins on progress. |
| Planned owners and actual owners differed for most features. In P3, CR-01, CR-02 and three of the four handover documents were all done by someone other than the planned owner. | `plan.md` stopped describing who was doing what, and individual evidence is harder to read. | Owners were changed in the group chat and the plan was updated afterwards, or not at all. |
| Work was spread unevenly across the four members. | Some members carried most of the implementation in some iterations. | Tasks were reassigned when they were not started, instead of the blocker being raised early. |
| PR #16 was merged without an approving review on GitHub. | The brief requires teammate approval before merging. | Time pressure on the last day; review was not enforced by branch protection. |
| NFR test gaps (D1 to D3) carried from P2 to the end. | Team NFR-03 to NFR-07 and NFR-10 are only partly evidenced (KI-08 to KI-10). | They were always the lowest priority behind features. |
| GitHub issues were used for only three features (FR-06, FR-07, FR-10). | The `issue` column of `traceability.csv` is mostly empty. | Issues were not part of starting work. |

## 6. Lessons for the next project

| Lesson | Concrete practice |
|---|---|
| Plan by dates, then check them halfway. | A 10-minute check-in at the middle of every iteration: each owner says what is merged, what is blocked, and whether the task needs to move. |
| An owner change is a decision, so record it. | Change the owner in the plan and the issue at the moment it is agreed in chat. |
| Make process rules automatic. | Turn on branch protection that requires one approving review, so a missed review cannot be merged. |
| Write the tests nobody owns first. | Schedule NFR and performance tests in the first week of an iteration, not as hardening at the end. |
| Start every task from an issue. | The issue holds the acceptance criteria and links the pull request, so traceability is filled in as you go. |
| Keep doing what worked. | Small commits per step, patterns that new features reuse, derived state over stored flags, tests on real old data, and reviews that re-run the build. |

## 7. Handover

The final release contents, known issues and how to build and run CampusPlan are in `README.md`, `user_guide.pdf` and `known_issues.csv`. The change requests and their test evidence are in `requirements-p3.md`, `change_impact.pdf` and `test-report/`. No defect is open that changes or loses stored data.
