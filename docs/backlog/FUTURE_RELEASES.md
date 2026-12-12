# Future releases (FUTURE_RELEASES.md)

Ideas and enhancements outside the approved first-release scope ([`../release/RELEASE_PLAN.md`](../release/RELEASE_PLAN.md)).
**Nothing here is built unless the owner explicitly moves it into the current release**, which is then
recorded in [`../release/SCOPE_CHANGE_LOG.md`](../release/SCOPE_CHANGE_LOG.md).

"Reviewed" says whether the owner has looked at the item as a future item. All dates are 2026.

## From the first release plan (identified 12 Dec)

| # | Idea | Problem it solves | Benefit | Module, mode | Depends on | Risks | Suggested priority | Reviewed |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| F01 | Billing for Individual, Family, Organization plans | No way to charge | Revenue | Accounts, Shared | Hosting, terms | Payments compliance | P2 | Yes, via D7 (12 Dec) |
| F02 | Open sign-up | Only invited people can join | Growth | Accounts, Shared | Billing, abuse limits | Spam, AI cost | P2 | Yes, via D6 |
| F03 | Platform AI key with per-model prices | People without their own key | Easier start | AI models, Shared | Billing | Cost | P2 | Yes, via D5 |
| F04 | Windows and Mac agents out of Beta | Reach desktop apps without APIs | RPA for orgs | Device agents, Shared | Real-device tests, signed installers | Untested paths | P2 | Yes, via D4 |
| F05 | Android and iPhone store releases | Phone apps not in stores | Phone use | Phone apps, Personal | Mobile work restarted | Store review | P2 | Yes, via D4 |
| F06 | Module Builder on | Custom pages under any agent | Flexibility | Modules, Shared | Its own journey tests | Experimental | P3 | Yes, via D3 |
| F07 | Record with Jizza on | Workflow from a screen recording | Faster building | Recording, Shared | Device agents out of Beta | Experimental | P3 | Yes, via D3 |
| F08 | Telegram on for users | Reach Jizza from Telegram | Convenience | Channels, Personal | Bot token, journey test | New surface | P3 | Yes, via D3 |
| F09 | Watches, check-ins, background tasks on for users | Jizza acting between chats | Proactive help | Proactive, Personal | Use data from release 1 | Unwanted actions, cost | P3 | Yes, via D3 |
| F10 | Kai household money in Family | Shared family finances | Family value | Kai, Family | Family baseline | Privacy | P2 | Yes, via D10 |
| F11 | Family Blueprints and household jobs | Chores and family plans | Family value | Blueprints, Family | Family baseline | Scope | P3 | Yes, via D10 |
| F12 | Children's accounts, shared family calendar, family-wide memory | Fuller family use | Family value | Family | Family baseline | Privacy, consent | P3 | No |
| F13 | More industry templates after IT firm | Faster org setup | Org adoption | Blueprints, Org | Org journey stable | None | P3 | No |
| F14 | Public organization listing and Discover in production | Find public organizations | Discovery | Listing, Org | Super Admin review flow | Moderation | P3 | No |
| F15 | Hermes ideas not built in #262: see the section below (leftovers 7 and 9 moved into the release as SC-002) | See below | Agent quality | Agents, Shared | #262 | Scope | P3 | Yes, 12 Dec (7 and 9 promoted) |

## From the personal-agent plan (identified 11 Dec, formerly personal-agent-leftovers.md)

Source: https://claude.ai/artifact/6rmm9E5N6wSX2hb9S4Dhua. Phases 1 to 4 are merged (#249, #250, #251).

| # | Idea | Problem it solves | Module, mode | Depends on | Suggested priority | Reviewed |
| --- | --- | --- | --- | --- | --- | --- |
| F16 | WhatsApp channel (G36): second kind in `channel_links` beside Telegram, same code linking, choices, Approve/Decline | Reach Jizza on WhatsApp | Channels, Personal | Meta business account, paid conversations, approved templates | P3 | No |
| F17 | Slack channel (G36): Slack app, OAuth per workspace, channel or DM routing | Work use in Slack | Channels, Org | Slack app | P3 | No |
| F18 | Phone Chat tab (G35) in Android and iPhone, continuing web conversations | Full chat on the phone | Phone apps, Personal | Mobile work restarted | P2 | No |
| F19 | Edit a draft before approving: approval card (web, Telegram) takes edited text, carried through `PermissionAnswered` | Today a draft can only be declined with a note | Watches, Personal | F09 | P3 | No |
| F20 | Eval pass rates in Settings › AI models (G46): store each run's pass rates, show latest per set | Reports live only in workflow files | Evals, Shared | F22 | P3 | No |
| F21 | Run evals after every prompt or model change (G46) | Weekly only today | Evals, Shared | F22 | P3 | No |
| F22 | Turn on the weekly eval run: add `ANTHROPIC_API_KEY` repo secret (`weekly-evals.yml` skips without it) | Evals never run | CI, Shared | Owner adds secret | P3 | No |
| F23 | Channels, watches and check-ins for organization members, with an owner switch per feature | Unanswered plan question | Proactive, Org | F09 | P3 | No |
| F24 | Diary privacy (G7): keep Days entries 90 days, personal only, never shown to org admins; add the clean-up | No clean-up today | Diary, Personal | none | P2 | No |
| F25 | Background task spend (G18): tag model usage with the job id and count exactly | Slight overcount | Usage, Personal | F09 | P3 | No |
| F26 | Recipe apps (G14) enforced by limiting tools while the recipe runs | Guidance only today | Recipes, Personal | Recipes stable | P3 | No |
| F27 | Email answer links (G37): approve by link with a short-lived step-up | Link can only decline | Notifications, Shared | Security review | P3 | No |
| F28 | Watch sources beyond MCP "When something new arrives": API triggers and webhooks | Fewer events to react to | Watches, Personal | F09 | P3 | No |
| F29 | Mac setup: `JIZZA_TELEGRAM_BOT_TOKEN` in `logs/start-backend.sh` from a @BotFather bot | Telegram can't run on the Mac | Channels, Personal | Owner makes the bot | P3 | No |

## From the Hermes build (identified 12 Dec, formerly hermes-leftovers.md)

Source: https://claude.ai/artifact/E5vkZijxPkP6466nyrb4kc, built in Jizza #262. Leftovers 7 and 9 were moved into the release on 12 Dec 2026 (SC-002, backlog T38 and T39).

| # | Idea | Problem it solves | Module, mode | Depends on | Suggested priority | Reviewed |
| --- | --- | --- | --- | --- | --- | --- |
| F30 | Background hand-off for several specialists at once (`delegate_to_specialists` gets `in_background`) | Only single hand-offs go to the background | Delegation, Personal | none | P3 | Yes, 12 Dec (left for later) |
| F31 | Step-up before sharing an organization recipe (`@StepUpRequired`, like agent templates) | Recipes publish without re-authentication | Recipes, Org | none | P3 | Yes, 12 Dec (left for later) |
| F32 | Pause members' copies when a shared recipe is withdrawn | Copies keep working after withdrawal | Recipes, Org | none | P3 | Yes, 12 Dec (left for later) |
| F33 | Share a recipe with some job titles only, using positions from `org_connection_lends` | Shared recipes reach every member | Recipes, Org | none | P3 | Yes, 12 Dec (left for later) |
| F34 | Approval rates of recipe suggestions per agent (pairs with memory review "proposal approval stats") | No measure of suggestion quality | Memory review, Personal | none | P3 | Yes, 12 Dec (left for later) |
| F35 | Loop guard and scheduling limits in Settings (`jizza.agents.loop.loop-guard`, `repeat-notice`, `repeat-stop`, `jizza.scheduler.allow-agent-scheduling-in-runs`) | Configuration only today | Agents, Shared | none | P3 | Yes, 12 Dec (left for later) |
| F36 | Show what a specialist left open (`left`) to the person as a list in chat | Only Jizza sees it | Chat, Personal | none | P3 | Yes, 12 Dec (left for later) |

## How to add an item

Add a row with the next F number, the date identified, and Reviewed = No. Do not start work on it.
