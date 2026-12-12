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

1. **Background hand-off for several specialists at once.** `delegate_to_specialists` has no `in_background`; only the single hand-off has it.
2. **Step-up before sharing an organization recipe.** Agent templates need a fresh re-authentication to publish; recipes don't, because they are guidance text with no tools. Add `@StepUpRequired` if Owners want the same rule.
3. **Pause members' copies when a shared recipe is withdrawn.** Agent templates offer this; recipe copies always keep working today.
4. **Share a recipe with some job titles only.** Today a shared recipe goes to every member who can see templates. Use the positions from org lends (`org_connection_lends`) to target it.
5. **Approval rates of recipe suggestions.** Count approved, edited and dismissed recipe suggestions per agent (pairs with memory review item 6, "proposal approval stats").
6. **Loop guard and scheduling limits in Settings.** `jizza.agents.loop.loop-guard`, `repeat-notice`, `repeat-stop` and `jizza.scheduler.allow-agent-scheduling-in-runs` are configuration only.
7. **Unconfirmed actions in chat after a restart.** The "don't repeat an action that has no result" rule covers background tasks. A chat turn continued after a restart (G21) should get the same list.
8. **Show what a specialist left open in the chat.** `left` reaches Jizza's reasoning but is not shown to the person as a list.
9. **End-to-end test of a recipe suggestion with a real model.** `ProposalReader` is unit tested; the nightly review's recipe prompt has not been run against a live model. Add it to the weekly evals.
