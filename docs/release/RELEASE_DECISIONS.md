# Release decisions (RELEASE_DECISIONS.md)

Product and technical decisions for the first release, with rationale and consequences. Newest first.
Approved by the owner on 12 Dec 2026 08:01 UTC ("approved", taking every recommendation below).

| ID | Decision | Rationale | Consequence |
| --- | --- | --- | --- |
| D1 | Release line is `release/R1_0_0`, cut from `release/M4_0_0` after Hermes PR #262 merges; it becomes the default branch; only release-backlog work goes in | `main` is 722 commits behind; CI did not run on release branches | All release PRs target `release/R1_0_0`; CI runs on pushes to it |
| D2 | The Hermes build (#262) is the last owner-approved addition, logged as SC-001; the freeze starts at plan approval | Owner asked for it before the plan existed; phases 0-1 are security and reliability fixes | Anything new after 12 Dec goes to FUTURE_RELEASES.md unless the owner moves it in |
| D3 | Switches on at release: Personal core, Org Blueprints, Org mode, Reach ladder, Vita, Kai, Cato. Off: Module Builder, Record with Jizza, Telegram, watches, check-ins, background tasks unless proven | Ship what the journeys need; keep experiments off | `application-prod.yml` sets the matrix (T06) |
| D4 | Only the browser extension ships inside the release gate, packaged (not a dev build). Windows, Mac, Android, iPhone agents are Beta, outside the gate | Never verified on real devices; mobile paused since 14 Nov | T20 packages the extension; other agents in FUTURE_RELEASES.md |
| D5 | Each account brings its own AI key; the platform key covers only a small daily allowance (`JIZZA_LLM_BUDGET`, 5.0 per 24h today) | No billing yet; limits platform cost | T18: clear message when no key or the allowance is used |
| D6 | Invite-only early access: open sign-up off, invitations on | Control first users; no billing or abuse limits yet | `JIZZA_ALLOW_ADDITIONAL_USERS=false` in production |
| D7 | No billing in the first release; Individual, Family and Organization are free account types | Billing needs hosting, terms and payment work | Billing in FUTURE_RELEASES.md |
| D8 | Owner chooses a host and a mail provider before Milestone 4; an options page will be prepared | No production environment exists | T21, T24 to T28 blocked until chosen |
| D9 | First production Super Admin comes from `jizza.security.super-admin.email` (SuperAdminBootstrapper); owner names the address at deploy | The mechanism already exists | Closes the earlier open question; T30 tests it |
| D10 | Family baseline = create, invite, roles, leave, Family home, Vita sharing with consent. Kai household money and family Blueprints stay off | Reuse Personal; don't delay the P0 modes | RELEASE_PLAN.md section 6; T09 |

## Standing decisions carried into the release

- Workflows run on deterministic built-in steps, not AI decisions (owner, 21 Oct 2026).
- Reach order is MCP, then API, then RPA, with a per-action pin (owner, 9 Dec 2026).
- 4 autonomy levels stay as they are.
- Three account types: Individual, Family, Organization; Family is its own type (owner, 27 Nov 2026).
- The organization Job engine is the only thing that moves a Job forward.
