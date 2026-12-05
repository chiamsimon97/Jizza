# Web redesign: feature preservation audit (2026-12-05)

Before = release/M3_0_0 at 762fc9d5 (just before PR #217). After = release/M3_0_0 at 6292cb68 plus PR fix/redesign-feature-audit. Menus were recorded by running the real navigation.ts of each version for every account type, role (Owner, Admin, Developer, User) and switch state (all off, Blueprints available but not on, Blueprints on, Health+Money+My medicines on). Routes were compared from App.tsx; removed buttons, links and tabs from the redesign diff (762fc9d5..9a66edd1) were checked one by one.

## Result
- No route was removed (8 added: /welcome, /health, /money, /family, /inbox, /career, /recordings/jizza/:id, /connectors/*).
- Every menu or Settings destination from before is still in the menu or Settings for the same account, role and switch state, except Discover, which moved to the account menu.
- Why Blueprints and Jobs looked missing: (1) the backend was restarted on 2026-12-04 without JIZZA_ORG_BLUEPRINTS_ENABLED (default false), which hides all Blueprints entries; (2) before Blueprints is turned on they were hidden (fixed in #227); (3) Jobs had been renamed "All jobs" (named Jobs again here).
- Orphaned routes (nothing links to them): only redirects (/autonomy, /build, /connections, /conversations, /inbox) and public form links (/f/:token). /settings/whose-memory is linked from Settings › Blueprints and Memory.

## Menu and Settings destinations

| Address | Before | Now | Accounts |
|---|---|---|---|
| `/activity` | Activity › Activity | Activity › Activity | Personal |
| `/agents` | Agents › Agents | Agents › Agents | Personal |
| `/blueprints` | Blueprints › Blueprints | Blueprints › Blueprints | Family, Organization |
| `/blueprints/templates` | Blueprints › Templates | Blueprints › Starter packs | Family, Organization |
| `/chat` | Chat › Chat | Chat › Chat | Personal |
| `/connectors` | Automation › Connectors | Automation › Apps | Organization, Personal |
| `/discover` | Discover › Discover | Account menu › Find an organization to join | Organization, Personal |
| `/forms` | Build › Forms | Routines › Forms | Personal |
| `/functions` | Build › Functions | Routines › Functions | Personal |
| `/guardrails` | Automation › Guardrails | Automation › Permissions | Personal |
| `/members` | Members › Members | Members › Members | Family, Organization |
| `/memory` | Agents › Memory | Agents › Memory | Personal |
| `/my-medicines` | My medicines › My medicines | My medicines › My medicines | Personal |
| `/notifications` | Notifications › Notifications | Inbox › Inbox | Organization, Personal |
| `/organization/guardrails` | Organization › Guardrails | Organization › Organization limits | Organization |
| `/organization/listing` | Organization › Public listing | Organization › Public listing | Organization |
| `/people/access` | People › Positions and access | People › Job titles and access | Family, Organization |
| `/people/chart` | People › Org chart | People › Org chart | Family, Organization |
| `/procedures` | Build › Procedures | Routines › Procedures | Personal |
| `/recordings` | Build › Recordings | Routines › Recordings | Personal |
| `/runs` | Activity › Run history | Activity › Routine runs | Personal |
| `/settings/ai-models` | Account › AI models | Account › AI models | Organization, Personal |
| `/settings/devices` | Account › Devices | Account › Devices | Personal |
| `/settings/general` | Account › General | Account › General | Family, Organization, Personal |
| `/settings/security` | Account › Security | Account › Security | Family, Organization, Personal |
| `/tasks` | Tasks › Tasks | Routines › Scheduled tasks | Personal |
| `/usage` | Activity › Usage | Activity › Spending | Personal |
| `/work/jobs` | Work › Jobs | Work › Jobs (was "All jobs"; named Jobs again in this PR) | Family, Organization |
| `/work/panel` | Work › Blueprint panel | Household jobs › Household jobs | Family, Organization |
| `/workflows` | Build › Workflows | Routines › Workflows | Personal |

## Pages that were not menu entries before (reached from pages)

| Item | Before | Now |
|---|---|---|
| Vita Health (all views) | Agents › Vita › Health tab | Health in the menu (/health); old ?tab=health links redirect |
| Kai Portfolio (built views) | Agents › Kai › Portfolio tab | Money in the menu (/money); ?tab=portfolio redirects. Unbuilt placeholders (Proposals, Schedules, Sharing) are hidden from Kai's sub-menu but still open by link |
| Agent Guardrails tab | Agent page › Guardrails | Agent page › Permissions (?tab=guardrails still opens it) |
| My work | Tasks › My work | Routines › Scheduled tasks › My work (/tasks/my-work), plus a line in the Inbox |
| New agent, agent detail, form builder, function detail | from their lists | unchanged |
| Service editor, MCP server page | full pages from Connectors | inside Settings › Apps (same addresses) |
| Membership requests | account menu › Pending requests | account menu › Invitations (/invitations) |
| Whose memory is whose | Memory button; /settings/whose-memory | unchanged |
| Help | account menu › Get help | sidebar foot › Help |
| Settings | account menu › Settings | sidebar foot › Settings |
| Inbox stat tiles (Waiting on you, Urgent, Unread) | Notifications page | the Needs you tab and the Urgent and Unread filters (same filters) |

## Organization Blueprints surfaces (all need JIZZA_ORG_BLUEPRINTS_ENABLED=true and Blueprints turned on for the account)

| Surface | Now |
|---|---|
| Org chart, teams (units), seats, Add team, Move, Archive | People › Org chart |
| Unit notes | People › Org chart › a team's Notes |
| Out of office, stand-ins, leave | People › Org chart › My out of office (and per seat) |
| Positions, levels, Check a person | People › Job titles and access |
| Members | People › Members (Organization › Members while Blueprints is off) |
| Blueprint panel, metro map, Where work waits | Work › Overview (List / Metro map toggle, Where work waits) |
| Jobs list, filters | Work › Jobs |
| Post a job | Work › Post a job button (/work/post) |
| Job page, step actions, Make this a blueprint (Ad-hoc) | Work › Jobs › a job (/work/jobs/:id) |
| Blueprints list, New blueprint | Blueprints › Blueprints |
| Designer, dry run (test run), publish check, health check, replay, versions, repeats | Blueprints › a blueprint (/blueprints/:id) |
| Templates and packs, people import (CSV), invite planned | Blueprints › Starter packs |
| Calendar, working days, holidays, clocks and reminders, prefix, agent switches | Settings › Blueprints (Owner/Admin) |
| Turn Blueprints on | Settings › Blueprints, or Work/People/Blueprints entries before it is on (#227) |
| Ad-hoc blueprint posting | from chat (post card), as before |

## Feature switches

| Switch | Hides when off |
|---|---|
| JIZZA_ORG_BLUEPRINTS_ENABLED (default false) | Work, People (Org chart, Job titles), Blueprints, Settings › Blueprints, My work, Household jobs |
| JIZZA_HEALTH_ENABLED | Health page and menu entry, My medicines |
| JIZZA_FINANCE_ENABLED | Money page and menu entry |
| Blueprints turned on per account | before: entries hidden; now: entries shown, each offering to turn it on |

## Guard
`src/components/layout/menuPreservation.test.ts` replays the recorded before-menus (`src/test/menuBeforeRedesign.json`, 42 scenarios) against the current navigation and App.tsx. It fails if a destination loses its route or its menu/Settings entry, unless the move is listed (Discover). Verified by deleting the Jobs tab: the test failed.
