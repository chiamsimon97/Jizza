# Scope change log (SCOPE_CHANGE_LOG.md)

Every approved change to the first release's scope. Newest first. Only the owner can approve a change.

## SC-002: Two Hermes leftovers moved into the release

| | |
| --- | --- |
| Date | 12 Dec 2026 |
| Requested change | Move Hermes leftovers 7 (unconfirmed actions in chat after a restart) and 9 (end-to-end test of a recipe suggestion with a real model) from Future releases into the first release, and build them now |
| Owner's approval | Chiam, 12 Dec 2026 09:44 UTC, project chat: "Add them and implement now" (reply to the coordinator's recommendation to add 7 and 9 only) |
| Previous scope | Both listed in `docs/backlog/hermes-leftovers.md` as left for later |
| New scope | T38 under R4 (nothing runs twice): a chat reply continued after a restart (G21) names the actions that started with no result and must not repeat them blindly, the same rule background tasks have. T39 under R16/R17 quality: the weekly live evals include the nightly review's recipe suggestions |
| Impact | No migration, no API change. M1 gains T38; M4 hardening gains T39. The other 7 Hermes leftovers stay in Future releases (F30 to F36) |
| Acceptance | T38: `ResumePromptTest` shows the unconfirmed action named with the do-not-repeat rule; finished or failed steps are not called unconfirmed. T39: `RecipeSuggestionLiveEvalTest` runs in `weekly-evals.yml` with 4 cases at the 0.8 pass bar; `RecipeSuggestionCasesTest` checks the grading in every build |

## SC-001: Hermes build counted into the release

| | |
| --- | --- |
| Date | 12 Dec 2026 |
| Requested change | Include the Hermes ideas build (Jizza PR #262 into `release/M4_0_0`) in the first release |
| Owner's approval | Chiam asked the "Evaluate Hermes ideas for Jizza" thread to implement its recommendations on release/M4_0_0 (before this plan), and approved plan decision D2 on 12 Dec 2026 08:01 UTC ("approved") |
| Previous scope | None (baseline plan v1.0) |
| New scope | Phase 0 org-content scope for lent apps in chat (security, feeds T13); Phase 1 loop guard and no scheduling from scheduled runs (reliability); Phase 2 recipe versions and review-suggested recipes; Phase 3 structured specialist results and long hand-offs to the background; Phase 4 organization recipes |
| Impact | #262 merged 12 Dec 2026 08:09 UTC (7fb8b367, migrations V142-V143); `release/R1_0_0` cut from that commit. Phase 3 changes core chat, so it stays in only if the Personal journey test (T07) passes with it. T23 explains recipes beside workflows and procedures |
| Acceptance | Phases 0-1 covered by T13 and T14. Phases 2-4 covered by the full baseline run (T02) and the Personal and Organization journeys (T07, T08) |
