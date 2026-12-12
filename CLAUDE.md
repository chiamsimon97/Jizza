# Rules for agents working on Jizza

Before starting any development task, enhancement, refactor or bug fix:

1. Read the current [`docs/release/RELEASE_PLAN.md`](docs/release/RELEASE_PLAN.md) on the release branch (not a copy from memory).
2. Name the requirement (R1 to R17) and backlog task ([`docs/release/RELEASE_BACKLOG.md`](docs/release/RELEASE_BACKLOG.md)) the work serves.
3. If it is a new feature outside the plan, add it to [`docs/backlog/FUTURE_RELEASES.md`](docs/backlog/FUTURE_RELEASES.md) and do not build it.
4. Only the owner can move work into the release; record it in [`docs/release/SCOPE_CHANGE_LOG.md`](docs/release/SCOPE_CHANGE_LOG.md) and update the plan.
5. Mark a task done only when its acceptance criteria pass, with evidence in the backlog or [`docs/release/RELEASE_TEST_REPORT.md`](docs/release/RELEASE_TEST_REPORT.md).

Security, data-loss and legal issues are escalated to the owner at once with the smallest fix.
Testing instructions: [`docs/TESTING.md`](docs/TESTING.md).
