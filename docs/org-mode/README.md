# Organization mode

Plan doc: https://claude.ai/artifact/GVKUt3QLsktrpfCxgDw4wB (restructured from the "Product Redesign &
Experience Blueprint", 9 Dec 2026). Base branch: `release/M3_0_0`. Org work stays out of `release/M2_4_0`.

## Purpose

Jizza runs a whole organization. Every person owns their own agents and adds the kinds of work they
do. Agents reach any application by an MCP connector or an API first and, when neither exists, by RPA
agents on the web (browser extension), Windows and Mac.

## Decisions (Chiam approved the recommendations, 9 Dec 2026)

| Decision | Chosen |
| --- | --- |
| Reach ladder order | MCP, then API, then RPA, with a pin per app ("first" or "only") |
| Who lends org connections | Owner and Admin; Developers may add but not lend |
| Mac agent | Swift native, macOS Accessibility, pairs through the existing gateway |
| The name "Work" | Cato's career page keeps Work; the org menu entry is now **Jobs** |
| Personal Home page | None: Chat stays the landing page, waiting items stay in the Inbox |
| Phase order | Reach ladder first |

## Rules (from the blueprint, kept)

- A connected app is not permission: an agent uses only what it was given; an org connection only for that org's Jobs.
- No agent raises its own access or autonomy; the org's ceiling always wins over a personal setting.
- Routines run on fixed built-in steps; AI may draft one, a person turns it on.
- The Job engine decides where a Job goes; a person's agent does only that person's part.
- A person's own Jizza, memory and agents stay theirs when they leave an org; org connections, Jobs and records stay with the org.
- Every refusal or pause says why in plain words, without secrets. The server checks every action.

## Phases and status

| Phase | What | Status |
| --- | --- | --- |
| 0 | Switches (`jizza.reach.ladder.enabled`, `jizza.org-mode.enabled`), org menu Work → Jobs, this folder | Done |
| 1 | Reach ladder: tools told their place per app, pins (V120 `app_reach_pins`), `/api/apps`, agent tool `apps_ways_in`, Settings › Ways into apps | Done |
| 2 | "Add a kind of work" page (`/add-work`): work, apps, how often → Jizza plans it in chat with the `add_work` screen guide (apps_ways_in, app_propose_agent, app_propose_workflow); linked from Agents and Get ready | Done |
| 3 | Org-owned connections lent to job titles (V121 `org_connection_lends`, `/api/organization/lends`, People › Apps for job titles, lent tools `lent_<lend>__<tool>` in members' agents) | Done |
| 4 | Mac agent: Swift menu bar app in `jizza-agent-iphone/Mac` (shares JizzaKit; jizza-agent-iphone PR #11), Accessibility click/type/read, files, CSV, screenshot, shell | Built, first compile on Mac CI |
| 5 | Jobs through members' agents: `apps_reached` evidence at hand-back (from the audit log), lent-app uses on the Job history, "How work reached apps" on the Jobs overview (`/api/organization/reach-summary`) | Done |
| 6 | Experience tidy: help guide "Lend apps to job titles", Ways into apps guide covers lent apps and the Mac agent, `lent_apps` page for Jizza's screen guide, Mac agent pointer on Ways into apps | Done |

## Phase 1: how the reach ladder works

- `ToolProvider.appWay(agentId, tool)` says which app a tool reaches and how (`AppWay`: app key, name,
  `ReachMethod` MCP/API/RPA). MCP, service-action and generated-tool providers implement it.
- `AppKeys.of(urlOrName)` gives one key per app: hosts of one domain meet (`mcp.zoho.com`,
  `api.zoho.com`, `www.zoho.com` → `zoho.com`); a name drops way-words ("Zoho CRM API" → `zoho-crm`).
- `DefaultCapabilityRegistry.toolsFor` runs `ReachOrdering`: when an app has tools from two or more
  ways, each tool's description gets "[Way N of M into App (…)]". A pin moves a way first; an
  exclusive pin withholds the app's other ways. It never adds a tool or widens access; guardrails
  judge each call as before. Off with `JIZZA_REACH_LADDER_ENABLED=false`.
- RPA ways are saved recordings (`web_recordings`, web and desktop) replayed by their workflow. The
  agent tool `apps_ways_in` lists them with the workflow id, and says what to do when an app has no
  way in (connect it, or record it with a paired RPA agent).
- (V120 used here.)

## Phase 2: Add a kind of work

- Page `/add-work` (personal accounts): what the work is, which apps (the person's apps from `/api/apps`
  as chips, plus typed ones) and how often. "Plan it with Jizza" opens a new chat in the dock and sends
  one plain message; the page's screen name `add_work` makes `JizzaOrchestrator.withScreen` add
  `ADD_WORK_GUIDE`.
- The guide has Jizza check each app with `apps_ways_in`, choose an existing agent or offer a new one
  (`app_propose_agent`), offer a routine of built-in steps (`app_propose_workflow`), and say how to add a
  way into an app that has none. Everything is a card; nothing is created or switched on by Jizza.
- Get Jizza ready keeps its checklist, with "Add the work you do" as a new step (the AI model step
  still comes first, since chat needs a model).

## Phase 3: org connections lent to job titles

- The Organization account has no agents (spec 2.12), so its MCP servers and API connectors reach work
  only when lent: `OrgLendUseCase` (Owner/Admin lend and take back; every member sees the list).
- A lend names a source (`mcp`/`api`), a job title (position) or everyone, which tools (empty = all
  switched-on), and "ask first" (default on: every call that changes something waits for the member).
- `OrgLentToolProvider` offers the lent tools to each holder's own agents as `lent_<8 of lend id>__<tool>`
  with a required `orgJobId`. A call runs only for a Job of that org with an open stage held by (or
  for) the member; it is written on the Job as an `app_used` event. The registry checks
  connector_use in the org (`workspaceOf`), and the tools join the reach ladder (`appWay`).
- Settings › Ways into apps lists "Lent by your organization" (`GET /api/apps/lent`).
- The People tab shows only while `jizza.org-mode.enabled` is on: `access/me` carries `orgMode`, and the
  client adds the marker `org_mode` to its permission list.
- Next free migration after this: **V122**.

## Phase 4: Mac agent

- No new repository could be created from the cloud session, so the agent lives in
  `jizza-agent-iphone/Mac` (SwiftPM, depends on `../JizzaKit`). It can move to `jizza-agent-mac` later.
- Actions are the catalog's `macos` ones; the server needed no change. See `Mac/README.md` and `Mac/REVIEW.md`.

## Phase 5: evidence on Jobs

- When a member's agent hands a stage back (`org_stage_hand_back`), `JobEvidence` reads the agent's
  successful tool calls since the stage started from the person's audit log (written by the registry,
  so the agent can't make it up), maps each to its app and way (`ToolProvider.appWays`) and records
  `apps_reached` {apps: [{app, method, calls}]} on the Job. No arguments or results are copied.
- Lent tools record `app_used` per call (phase 3). Both show in the Job's history in words.
- `OrgReachSummaryUseCase` (org_insights_view, Organization mode on): counts by way, top apps, lent uses
  for the last N days; the Jobs overview shows it as "How work reached apps".
- No migration (events table already exists).
