# Release backlog (RELEASE_BACKLOG.md)

Tracks execution of [`RELEASE_PLAN.md`](RELEASE_PLAN.md) v1.0. Every task names its requirement (R1 to R17).
Priority: P0 release blocker, P1 release quality, P2 useful, P3 future. Size: S under a day of agent work,
M one PR, L several PRs. A task moves to Done only with evidence.

Status values: Not started, In progress, Blocked, Done.

| ID | Task | Req | Mode | Pri | Milestone | Depends on | Acceptance | Verify | Size | Status | Evidence |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| T01 | Cut `release/R1_0_0` from `release/M4_0_0`, make it the default branch, run CI on pushes to it | all | Shared | P0 | M0 | D1, Hermes PR #262 merged | Branch exists; CI runs on every push to it | CI run link | S | In progress | Branch cut at 7fb8b367 (Hermes #262 merge) on 12 Dec 2026; CI push trigger added in #263; default branch switch pending |
| T02 | Full test run on the tip (mvn with PostgreSQL, vitest, Playwright) and baseline report | all | Shared | P0 | M0 | T01 | RELEASE_TEST_REPORT.md lists every failure | Report | S | Done | 12 Dec 2026: server 2,846/0 failed, web 1,755 passed, Playwright 35/55 after B1; findings B1-B3 in RELEASE_TEST_REPORT.md |
| T03 | Fix the 4 date-dependent Vita tests (VitaMedicines, VitaSharing) | R14 | Personal | P1 | M1 | T02 | Tests pass on any date | Run with a fixed clock | S | In progress | Pass on 12 Dec 2026 baseline; still to prove on other dates |
| T04 | JZ review ledger: each of JZ-01 to JZ-60 fixed, accepted or open | R1 | Shared | P0 | M0 | Owner shares the private review, or confirms from it | No open critical or high | Ledger in RELEASE_TEST_REPORT.md | S | Not started | |
| T05 | Close stale Jizza PRs #2, #6 to #10 | all | Shared | P2 | M0 | none | No open PR older than the release line | GitHub | S | Done | #2, #6, #7, #8, #9, #10 closed 12 Dec 2026 (reopen any if wanted) |
| T06 | Switch matrix in the `prod` profile of `application.yml` (section 4 of the plan) | R2 | Shared | P0 | M0 | D3 | Prod profile sets each switch; off areas show nothing | `ReleaseSwitchMatrixTest` | S | Done | `ReleaseSwitchMatrixTest` passes (2 tests) and fails if a value changes; PR #263 |
| T07 | Personal journey Playwright test (8 steps, desktop and 390 px) | R3-R7 | Personal | P0 | M1 | T02 | Passes 3 runs in a row | CI | M | Not started | |
| T08 | Organization journey test (12 steps, owner plus 2 members) | R8 | Org | P0 | M2 | T02 | Passes 3 runs in a row | CI | L | Not started | |
| T09 | Family journey test (7 steps) | R12 | Family | P1 | M3 | T02 | Passes | CI | M | Not started | |
| T10 | Job engine cannot be bypassed: agent tools cannot move, close or skip a stage or gate | R8 | Org | P0 | M2 | T08 | Every org tool tried from chat and agent step is refused | E2E | M | Not started | |
| T11 | Offboarding mid-Job test | R8 | Org | P0 | M2 | T08 | Removed member's stage reassigns, lent tools stop, org sessions end | E2E | M | Not started | |
| T12 | Two organizations plus a Family switching test | R2 | Shared | P0 | M2 | T02 | Only the active account's data on every page after a switch | Playwright | M | Not started | |
| T13 | Org privacy: health and money facts never reach org content | R8 | Org | P0 | M2 | Hermes Phase 0 (#262) | Test from chat, agent step and lent tool | E2E | S | Not started | |
| T14 | Restart and once-only tests (mid-run, mid-chat, due task, MCP retry) | R4 | Shared | P0 | M1 | T02 | Nothing runs twice; nothing lost | E2E with server kill | M | Not started | |
| T15 | Real-time reconnect (web and extension) | R7 | Shared | P1 | M1 | T02 | Reconnect within 30 s after a 60 s outage | Playwright, network off | S | Not started | |
| T16 | First-run path per account type | R9 | Shared | P0 | M1 | T06 | Individual reaches a first delegated task; Org owner reaches a posted Job; no dead ends | Playwright + screenshots | M | Not started | |
| T17 | Empty, loading, error and disabled states sweep | R9 | Shared | P1 | M1 | T16 | Every route checked at desktop and 390 px | Screenshot set | M | Not started | |
| T18 | No AI key or budget used up: plain message and next step | R3 | Shared | P0 | M1 | D5 | Chat shows what to do, never a raw error | E2E | S | Not started | |
| T19 | Export and delete cover every table added since October | R10 | Personal | P0 | M1 | T02 | Export holds Vita, Kai, Cato, recipes, diary; delete leaves no rows | DB test | M | Not started | |
| T20 | Package the browser extension (store or signed zip) | R6 | Shared | P1 | M4 | D4 | Installs without developer mode and pairs | Manual on Chrome | M | Not started | |
| T21 | Production OAuth client ids for the release connectors | R6 | Shared | P0 | M2 | D8 | Each release connector connects on production | Manual | S | Not started | |
| T22 | Health, Money, Work redesign (3 client PRs, docs/backlog/ui-redesign-areas.md) | R13 | Personal | P1 | M4 | T06 | Matches the redesign brief; area tests pass | Screenshots | L | Not started | |
| T23 | Workflow, procedure, recipe, skill wording in Help and screens | R15 | Personal | P1 | M1 | #262 | One help page; screens link to it | Review | S | Not started | |
| T24 | Embedding provider for production | R16 | Personal | P1 | M1 | D8 | Meaning search returns related notes on prod | Test query set | S | Not started | |
| T25 | Container image and deploy script | R11 | Shared | P0 | M4 | D8 | One command deploys a version; one rolls back | Staging dry run | M | Blocked (D8 host choice) | |
| T26 | Database backup and restore | R11 | Shared | P0 | M4 | T25 | Nightly backup; restore tested once | Restore drill | S | Blocked (D8) | |
| T27 | Error tracking, uptime check, alerts | R11 | Shared | P0 | M4 | T25 | A forced error and a stopped server both alert the owner | Drill | S | Blocked (D8) | |
| T28 | Production mail and push | R11 | Shared | P0 | M4 | D8 | Verification, invite, reset and push all arrive | Manual | S | Blocked (D8) | |
| T29 | Privacy policy and terms pages | R11 | Shared | P0 | M4 | Owner supplies or approves the text | Linked from sign-up and Settings | Review | S | Not started | |
| T30 | Super Admin on production via `jizza.security.super-admin.email` | R11 | Shared | P0 | M4 | D9 (owner names the address) | Named address gets the role on first sign-in, nobody else | Staging test | S | Not started | |
| T31 | Security re-check on the release candidate | R1 | Shared | P0 | M4 | all P0 | No new critical or high | /security-review + API sweeps | M | Not started | |
| T32 | Release and rollback checklist, staging rehearsal | R11 | Shared | P0 | M4 | T25-T30 | Full deploy, smoke test and rollback done once on staging | Checklist signed off | S | Not started | |
| T33 | Settle the Mac-only `jizza-client/src/auth/NotFamily.tsx` (commit with a test, or drop) | R12 | Family | P1 | M3 | Owner says whether it was intended | File in Git with a test, or removed from the Mac | Review | S | Not started | |
| T34 | Early-access invitations for Individual accounts: with sign-up closed, only org and Family invitations can let a new person register, and the closed message says "This Jizza already has its owner" | R1 | Shared | P0 | M1 | D6 | Super Admin can invite a person to an Individual account; closed sign-up message fits a multi-user service | E2E | M | Not started | Found 12 Dec 2026 in `DefaultAuthService` while doing T06 |
| T35 | Bring the Playwright suite up to date with the redesigned web app (finding B2) | R9 | Shared | P0 | M1 | T02 | All 55 existing browser tests pass on the tip; no test weakened or skipped | `npm run test:e2e` | M | Not started | 15 tests fail on old selectors and texts |
| T36 | Fix phone-width overflow on Memory, Guardrails, Activity, Usage, Run history and the phone menu (finding B3) | R9 | Shared | P1 | M1 | T35 | Nothing wider than 390 px; responsive tests pass | `responsive.spec.ts` | S | Not started | Elements reach 414 to 585 px |
| T37 | Stop the "unload is not allowed" console error from `sockjs-client` on current Chrome (finding B1) | R7 | Shared | P1 | M1 | T02 | No console error on any page; real-time updates still arrive and reconnect | Playwright + T15 | S | Not started | Hits every page |
| T38 | Chat reply continued after a restart (G21) names actions that started with no result and must not repeat them (Hermes leftover 7, SC-002) | R4 | Personal | P0 | M1 | none | Unconfirmed actions named with the background-task rule; finished and failed steps not called unconfirmed | `ResumePromptTest` (3 tests) | S | Done | `TurnRunner.resumePrompt`; 3 tests pass, 12 Dec 2026 |
| T39 | Weekly live evals check the nightly review's recipe suggestions (Hermes leftover 9, SC-002) | R17 | Personal | P1 | M4 | ANTHROPIC_API_KEY repo secret (F22) for the weekly run | 4 cases pass at 0.8 on a real model: repeated request becomes a recipe, one request doesn't, user's words update a recipe, a locked recipe is never updated | `RecipeSuggestionLiveEvalTest` in `weekly-evals.yml`; grading checked by `RecipeSuggestionCasesTest` (3 tests) | S | In progress | Built 12 Dec 2026; first live run waits on the repo secret |

## Owner actions the backlog waits on

- **D8:** choose a host and a mail provider (unblocks T21, T24 to T28).
- **D9:** name the production Super Admin email (T30).
- **T04:** share the private JZ review, or confirm its open items.
- **T29:** supply or approve privacy policy and terms text.
- **T33:** say whether `NotFamily.tsx` was intended.
- **T39 / F22:** add the `ANTHROPIC_API_KEY` repository secret so the weekly evals run.
