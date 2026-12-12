# Release test report (RELEASE_TEST_REPORT.md)

Test results, regressions, security findings, defects and accepted limitations for the first release,
measured against the quality gates in [`RELEASE_PLAN.md`](RELEASE_PLAN.md) section 9. Newest run first.

## Baseline run, 12 Dec 2026 (T02)

Tip: `release/R1_0_0` at 7fb8b367 (Hermes #262 merge) plus the release docs of PR #263. Run in the cloud
container with PostgreSQL 16 + pgvector, a stub model, and Playwright's Chromium (build 1243).

| Suite | Result |
| --- | --- |
| Server, `mvn test` (unit, DB and 79 API end-to-end suites) | **2,846 passed, 0 failed, 3 skipped** (446 classes). The 4 Vita date tests passed on this date |
| Web unit tests, `npx vitest run` | **1,755 passed** (239 files) |
| `ReleaseSwitchMatrixTest` (T06) | 2 passed |
| Browser end-to-end, `npm run test:e2e` (55 tests, desktop and phone) | **Run 1: 9 passed, 46 failed.** Run 2, with one browser warning set aside: **35 passed, 20 failed** |

### Browser end-to-end findings

| # | Finding | Tests hit | Kind | Backlog |
| --- | --- | --- | --- | --- |
| B1 | Every page logs "Permissions policy violation: unload is not allowed in this document". It comes from `sockjs-client` (real-time connection), which registers an `unload` listener that current Chromium refuses | 37 of 46 in run 1 | Browser compatibility, real users on current Chrome see the same console error | T37 |
| B2 | The suite still expects the pre-redesign app: unknown addresses now land on Home, not Chat; menu names, page headings ("Connect and imports"), the "New service" button, the export dialog's Password field, the sign-out button and the Kai Quick start text all changed | 15 (flows, pages, portfolio, resilience) | Test suite out of date | T35 |
| B3 | Five pages are wider than a 390 px phone screen: elements reach 414 to 585 px on Memory, Guardrails, Activity, Usage and Run history; the phone menu test cannot find Tasks | 5 to 7 (responsive) | Real layout defect at phone width | T36 |

Other baseline facts:

| Item | Result | Source |
| --- | --- | --- |
| Merged tip of `release/M4_0_0` before this run | No combined CI run; each PR passed on its own | GitHub Actions history |
| DB E2E tests on the Mac runner | Skipped (no Docker); they ran here | CI notes |
| Windows agent | Not yet verified on Windows | jizza-agent-windows REVIEW.md |

## Security review ledger (JZ-01 to JZ-60)

The December review is private. Fixes merged: #248 (critical, high), #256 (client, CI), #257 (devices),
#258 (data), #259 (infrastructure), #260 (workflows and AI), #261 (auth and config). Items seen in commit
messages: JZ-03, 08, 09, 11, 14 to 19, 22, 24, 26, 29, 34, 35, 37 to 48, 51 to 60. T04 fills in the status of
every item.

| Item | Severity | Status | PR | Note |
| --- | --- | --- | --- | --- |
| (T04) | | | | |

## Module readiness

Filled in at Milestone 4: each release-critical module is Ready, Ready with accepted limitations, Blocked,
or Not in this release.

## Accepted limitations

None yet.
