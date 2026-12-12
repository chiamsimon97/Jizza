# Jizza first release plan (RELEASE_PLAN.md)

**This file is the single source of truth for the first release's approved scope.**
Every task, in every thread, starts by reading the current copy of this file on the release branch,
finding the requirement (R1 to R17) it serves, and checking it is in scope. Work outside it goes to
[`../backlog/FUTURE_RELEASES.md`](../backlog/FUTURE_RELEASES.md) unless the owner approves moving it
in, which is then recorded in [`SCOPE_CHANGE_LOG.md`](SCOPE_CHANGE_LOG.md).

| | |
| --- | --- |
| Version | 1.1 (SC-002, 12 Dec 2026) |
| Approved by | Chiam (owner), "approved", 12 Dec 2026, 08:01 UTC, project thread "Plan Jizza's first release" |
| Approval covers | All recommendations D1 to D10 (see [`RELEASE_DECISIONS.md`](RELEASE_DECISIONS.md)) |
| Draft reviewed | https://claude.ai/artifact/5qw4t2ow8R6SYGDyogiwz5 |
| Audited at | Jizza `release/M4_0_0` 02338d12 (migrations to V141); jizza-agent-core and -android `release/M1_0_0_Beta` 47894bd / 273aa5e; browser `main` aece45f (0.44.2); iphone `main` d46bc3c; windows `main` 5f753e6 |
| Release line | `release/R1_0_0`, cut from `release/M4_0_0` at 7fb8b367 (Hermes PR #262 merge, 12 Dec 2026); migrations to V143, next free V144 (D1) |
| Scope changes | SC-001 Hermes build; SC-002 Hermes leftovers 7 and 9 (see change log) |
| Current status | **Milestone 0 (Foundation), in progress** |

## 1. Release objective

| Mode | Priority | Objective |
| --- | --- | --- |
| Organization | P0 | Stable organization platform with its core operational workflows |
| Personal | P0 | Complete and reliable personal AI workforce experience |
| Family | P1 | Sensible initial Family experience, reusing Personal |

Release readiness is measured by the quality gates in section 9, never by the number of features.
The organization Job engine stays the only thing that moves a Job forward: agents do the work inside a
stage and never choose the next stage or skip a gate.

## 2. What the audit found

Most features are already built. What is missing is proof that the full journeys work end to end on
the release tip, and everything needed to run Jizza for real customers outside the owner's Mac.

1. No production environment: no hosting, deploy script or container image, backups, error tracking or production mail.
2. Journeys not proven end to end: modules have API tests, but no single test walks a whole journey.
3. Release line unclear: `main` is 722 commits behind `release/M4_0_0`; CI runs only on pull requests and `main`.
4. Eight feature switches decide what users see; the release fixes which are on (D3).
5. Device agents unverified on real devices (Windows never run on Windows; phone apps paused; extension is a developer build).

Other findings: the Mac runs bffd08f9 (behind security PRs #256 to #261); stale Jizza PRs #2 and #6 to #10;
4 date-dependent Vita E2E tests fail; the December security review (JZ-01 to JZ-60) is private, fixed in
#248 and #256 to #261, with no public ledger of what remains; an untracked `NotFamily.tsx` exists on the Mac only.

Evidence counted: 443 Java test classes, 79 API end-to-end suites, 238 web unit test files, 5 Playwright suites.
The audit read code, tests and history; it did not run the suites. "Needs Verification" means a test to run in M0.

## 3. Module status (baseline)

No module is Complete until it passes an end-to-end run on the release tip.

| Module | Mode | Status at baseline | Gap for release | Pri | Req |
| --- | --- | --- | --- | --- | --- |
| Sign-up, sign-in, two-step, recovery | Shared | Needs Verification | Re-run on tip after #261; real mail for verification | P0 | R1 |
| Workspaces and switching | Shared | Needs Verification | Person in 2 orgs + a Family switching | P0 | R2 |
| Members, invitations, roles | Org, Family | Needs Verification | Invitations need mail; Family has no Developer role | P0 | R8, R12 |
| Offboarding | Org | Needs Verification | Removed member: lent tools, open stages, sessions all stop | P0 | R8 |
| Jizza chat and specialists | Personal | Needs Enhancement | Hermes changes delegation; fresh pass on tip | P0 | R3 |
| Agents (create, configure, model) | Personal, Org | Needs Verification | Settings survive restart; phone width | P0 | R3 |
| Memory and memory review | Personal | Needs Verification | Production embedding provider | P1 | R16 |
| Workflows and builder | Shared | Needs Verification | 10 sample workflows on tip; failed-step recovery | P0 | R4 |
| Tasks and scheduler | Personal | Needs Verification | Restart during a due task runs it once | P0 | R4 |
| Procedures and recipes | Personal | Inconsistent | One explanation of workflow, procedure, recipe, skill | P1 | R15 |
| Guardrails and approvals | Shared | Needs Verification | No action above its level on chat, workflow, job paths | P0 | R5 |
| Connectors (API, OAuth, MCP) | Shared | Needs Enhancement | MCP once-only retry test; production OAuth client ids | P0 | R6 |
| Reach ladder | Shared | Needs Verification | Fallback order with one app reachable three ways | P1 | R17 |
| Notifications and activity | Shared | Needs Verification | Production push and mail; real-time reconnect | P0 | R7 |
| Usage and AI models | Shared | Needs Verification | Clear message when key or budget runs out | P0 | R3 |
| Onboarding | Personal, Org | Needs Enhancement | One first-run path per account type, no dead ends | P0 | R9 |
| Home, navigation, settings | Shared | Needs Enhancement | Health, Money, Work pages not redesigned | P1 | R13 |
| Vita (health) | Personal, Family | Buggy | 4 date-dependent test failures | P1 | R14 |
| Kai (money) | Personal | Needs Verification | Tax badges stay; Kite stays signed in | P1 | R14 |
| Cato (work record) | Personal | Needs Verification | Journey check with switch on | P1 | R14 |
| Org Blueprints and structure | Org | Needs Verification | Full journey test | P0 | R8 |
| Org Jobs and routing | Org | Needs Verification | Agent runtime cannot skip a stage or gate | P0 | R8 |
| Org-lent apps and connections | Org | Needs Enhancement | Health and money facts never reach the org | P0 | R8 |
| Org guardrails, agent templates | Org | Needs Verification | Part of the org journey | P0 | R8 |
| Public listing and Discover | Org | Needs Verification | Not needed for first customers | P3 | Future |
| Family home and sharing | Family | Incomplete | Family journey written and tested | P1 | R12 |
| Web automation and browser extension | Shared | Needs Enhancement | Packaged extension, not a dev build | P1 | R6 |
| Data export and delete account | Personal | Needs Verification | Covers every table added since October | P0 | R10 |
| Module Builder | Shared | Experimental | Off | P3 | Future |
| Record with Jizza | Shared | Experimental | Off | P3 | Future |
| Channels, watches, check-ins, background tasks | Personal | Experimental | Off (morning brief stays on, R17) | P3 | Future |
| Windows agent, Mac agent, Android and iPhone apps | Shared | Experimental / Needs Verification | Beta, outside the release gate (D4) | P2 | Future |

## 4. Approved scope

### A. Release critical (P0)

- **R1 Accounts and security:** invite-only sign-up, sign-in, two-step, recovery, sessions, step-up, smart sign-in; every JZ review item fixed or accepted.
- **R2 Workspaces and isolation:** Individual, Organization, Family; switching; no data crosses accounts.
- **R3 Personal Jizza and specialists:** chat, threads, routing to Vita, Kai, Cato and custom agents, delegation; plain messages when no AI key or budget.
- **R4 Workflows, tasks and execution:** deterministic steps, scheduler, failed-step recovery, continue after restart, nothing runs twice (including a chat reply continued after a restart, SC-002).
- **R5 Guardrails and approvals:** 4 autonomy levels, kill switch, approval cards, org gates with reasons.
- **R6 Connections:** API services, OAuth, MCP servers, Ways into apps, browser extension (packaged).
- **R7 Notifications and activity:** inbox, push, email, audit log, run history, real-time reconnect.
- **R8 Organization:** create, structure, members, roles, positions, Blueprint, Jobs, routing, lent apps, org guardrails, offboarding, several organizations, org privacy.
- **R9 Onboarding:** one first-run path per account type with clear empty, loading, error and disabled states.
- **R10 Data rights:** export and delete account covering every area.
- **R11 Operations:** hosting, deploy and rollback, backups, monitoring, mail, push, CI on the release branch, privacy policy and terms, production Super Admin.

### B. Release important (P1)

- **R12 Family baseline** (section 6).
- **R13 Area redesign:** Health, Money, Work pages in the new look ([`../backlog/ui-redesign-areas.md`](../backlog/ui-redesign-areas.md)).
- **R14 Vita, Kai, Cato quality:** date-dependent Vita tests fixed; Kite stays signed in across restarts; tax figures keep "Needs verification" badges.
- **R15 One name for reusable work:** Help and screens explain workflow, procedure, recipe and skill in one place (wording only).
- **R16 Production memory search:** embedding provider decided so meaning search works without Ollama.
- **R17 Reach ladder check and morning brief** (both on by default today); recipe suggestions from the nightly review checked against a real model in the weekly evals (SC-002).

### C. Excluded from this release

Module Builder, Record with Jizza, Telegram and other channels, watches, check-ins, background tasks
(except as used internally by the Hermes hand-offs, see SC-001), public organization listing and Discover,
Windows, Mac, Android and iPhone agents (Beta), billing, open sign-up, platform AI key pricing, Kai household
money, family Blueprints. Each is listed with its reason in `FUTURE_RELEASES.md`.

### Feature switch matrix (D3)

| Switch | Release value |
| --- | --- |
| `JIZZA_ORG_BLUEPRINTS_ENABLED` | true |
| `JIZZA_ORG_MODE_ENABLED` | true |
| `JIZZA_REACH_LADDER_ENABLED` | true |
| `JIZZA_HEALTH_ENABLED` (Vita) | true |
| `JIZZA_FINANCE_ENABLED` (Kai) | true |
| `JIZZA_PROFESSIONAL_ENABLED` (Cato) | true |
| `JIZZA_MODULES_ENABLED` | false |
| `JIZZA_RECORD_WITH_JIZZA_ENABLED` | false |
| `JIZZA_ALLOW_ADDITIONAL_USERS` (open sign-up) | false (D6) |
| Telegram (`JIZZA_TELEGRAM_BOT_TOKEN`), watches, check-ins | not set / off |

## 5. Journeys that must pass

**Personal:** 1 Registration, 2 Onboarding, 3 Configure Jizza (AI key, model), 4 Configure specialists,
5 Connect capabilities (one OAuth app, one MCP server, packaged extension), 6 Delegate work, 7 Execute
(restart mid-run continues once), 8 Review result (inbox, push, Activity). Desktop and 390 px.

**Organization:** 1 Create organization, 2 Configure structure, 3 Invite members, 4 Assign roles and positions,
5 Configure Blueprint (Owner/Admin lend apps, Developer cannot), 6 Create Job, 7 Route Job (matches dry run,
no AI picks the route), 8 Member's Jizza receives it (Waiting for me, phone), 9 Specialist executes (no health
or money facts reach the org), 10 Approval (reject returns with reason), 11 Job progresses (evidence), 12 Completion
(audit verify passes). Also: offboarding mid-Job, several organizations, isolation sweeps.

## 6. Family baseline (R12)

1. An Individual owner creates one Family (never at sign-up).
2. The owner invites members by email; members accept from their own account.
3. Roles are Owner, Admin and User only.
4. A member can leave; the owner cannot leave without handing over ownership.
5. The Family home shows members, open invitations and how health sharing works.
6. Vita sharing between members, each share waiting for the other person's acceptance.
7. Switching between Individual and Family shows the right home every time; Chat and agents stay in the Individual account.

Out: Kai household money, family Blueprints, children's accounts, shared calendars, family-wide memory.
Open: whether the Mac-only `jizza-client/src/auth/NotFamily.tsx` belongs in the release (backlog T33).

## 7. Milestones (by dependency, no dates)

| Milestone | Tasks | Gate |
| --- | --- | --- |
| M0 Foundation | T01, T02, T04, T05, T06 | Plan approved; release branch with CI; baseline test report; switch matrix in prod config; no open critical or high security item |
| M1 Personal ready | T03, T07, T14 to T19, T23, T24, T34 to T38 | Personal journey green 3 runs in a row on desktop and 390 px; restart tests green |
| M2 Organization ready | T08, T10 to T13, T21 | Organization journey, bypass, offboarding, switching and privacy tests green |
| M3 Family ready | T09, T33 | Family journey green; NotFamily settled |
| M4 Hardening | T20, T22, T25 to T32, T39 | Staging rehearsal done; security re-check clean; owner signs the release checklist |

M1 and M2 run side by side after M0. M3 needs M0 and the shared parts of M1. Operations tasks T25 to T30
start as soon as hosting is chosen (D8) and run alongside M1 to M3. T22 is client-only and can run any time after M0.

## 8. Risks

| Risk | Mitigation |
| --- | --- |
| Scope keeps growing | Freeze at approval; new ideas to FUTURE_RELEASES.md |
| No hosting decision | Decide D8 during M0 |
| Health and money data under real users | Privacy policy, terms, tax badges, consent on shares |
| Mac is the only server and CI runner | Staging host plus cloud CI for the DB tests |
| Journey tests find deep bugs | Run T07 and T08 first in their milestones |
| Flyway runs forward only (to V141) | Backup before each deploy; restore drill (T26) |
| Private security review | JZ ledger (T04) in the test report |
| Device agents differ from the web | Only the browser extension inside the release gate |

## 9. Quality gates

Each release-critical module ends as Ready, Ready with accepted limitations, Blocked, or Not in this release,
recorded in [`RELEASE_TEST_REPORT.md`](RELEASE_TEST_REPORT.md).

| Gate | Pass when |
| --- | --- |
| Functional | Personal, Organization, Family journeys green 3 runs in a row; approve and reject both tested; every failed step offers Try again, Skip or Stop |
| Security | No open critical or high; isolation, role matrix and API contract sweeps green; no agent action above its guardrail level; offboarding green |
| Reliability | Restart, once-only, reconnect and connector-failure tests green |
| Experience | Every route checked at desktop and 390 px for empty, loading, error and disabled states; correct account context |
| Operations | Deploy, rollback and restore each done once on staging; alerts reach the owner; production mail and push tested |
| Sign-off | Owner reads the test report and says the release can go |

## 10. Working rules

- Before any task: read this file, name the requirement, check scope, acceptance and dependencies.
- Classify each task: approved requirement, gap, bug, needed quality/security fix (do it); new feature (FUTURE_RELEASES.md); owner-approved addition (update this file + SCOPE_CHANGE_LOG.md); unclear (ask the owner).
- Never add features because they seem useful, change priorities, or start unrelated refactors.
- Security, data-loss and legal issues are escalated at once with the smallest fix, and logged.
- A task is done only when its acceptance criteria pass with evidence in RELEASE_BACKLOG.md or RELEASE_TEST_REPORT.md.
- When a requirement is completed, update its status here and keep its original acceptance criteria.
