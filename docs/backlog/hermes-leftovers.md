# Backlog: Hermes Agent ideas, what we left for later

Source: the read-only evaluation "Hermes Agent ideas for Jizza" (https://claude.ai/artifact/E5vkZijxPkP6466nyrb4kc, 12 Dec 2026).
Phases 0 to 4 are built on branch `claude/project-thread-trw7s7` into release/M4_0_0, with the recommended answers from section H of the evaluation.
Migrations used: V142 (recipe versions), V143 (organization recipe templates). Next free: V144.

## What was built

- **Phase 0.** Lent organization apps (`lent_*` tools) now mark the turn as organization content, so Vita and Kai facts are kept out of it, the same as `org_*` tools already did. The suspected gap S1 was only real for lent apps.
- **Phase 1.** `LoopGuard` in the agent loop (same call repeated, short cycles, same error repeated: note first, then stop, with `agent.loop_stopped` in Activity). The 8-tool-round cap stays. Scheduled runs cannot create schedules (`jizza.scheduler.allow-agent-scheduling-in-runs`, default false). Background tasks cut off mid-action are told which actions have no result and must not repeat them.
- **Phase 2.** Recipe versions with restore and lock, `source` (person, review, org), "not used for 60 days" mark. The memory review suggests `recipe` (from at least two similar requests) and `recipe_update`, always for approval, with HiddenOrders text dropped.
- **Phase 3.** Specialist answers carry `status` (done, partly, blocked, failed), `left` and `tools_used`. `delegate_to_specialist` takes `in_background` to propose the hand-off as background work.
- **Phase 4.** Organization recipe templates: Owner or Admin writes and shares (Organization > Shared recipes), members add a personal copy, later versions are taken only when the member chooses.

## Left for later

Moved on 12 Dec 2026 into [`FUTURE_RELEASES.md`](FUTURE_RELEASES.md) (items F30 to F36), the one list of future work.
Leftovers 7 and 9 were moved into the first release (scope change SC-002 in
[`../release/SCOPE_CHANGE_LOG.md`](../release/SCOPE_CHANGE_LOG.md), backlog T38 and T39).
