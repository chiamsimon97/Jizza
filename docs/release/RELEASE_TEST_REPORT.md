# Release test report (RELEASE_TEST_REPORT.md)

Test results, regressions, security findings, defects and accepted limitations for the first release,
measured against the quality gates in [`RELEASE_PLAN.md`](RELEASE_PLAN.md) section 9. Newest run first.

## Baseline (12 Dec 2026, from the audit, before any run)

Not yet run on the release tip (T02). Known from history:

| Item | Result | Source |
| --- | --- | --- |
| Vita E2E VitaMedicines, VitaSharing (4 tests) | Fail, date-dependent, on every branch since early Dec | Earlier thread runs; T03 |
| Merged tip of `release/M4_0_0` (02338d12) | No combined CI run; each PR passed on its own | GitHub Actions history |
| DB E2E tests on the Mac runner | Skipped (no Docker) | CI notes |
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
