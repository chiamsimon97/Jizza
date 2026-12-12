# Scope change log (SCOPE_CHANGE_LOG.md)

Every approved change to the first release's scope. Newest first. Only the owner can approve a change.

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
