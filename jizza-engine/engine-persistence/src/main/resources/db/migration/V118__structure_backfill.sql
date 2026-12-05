-- Agent Structures, memory review (Cato spec 3.8).
--
-- A new suggestion kind, 'move': a loose fact that fits an agent's record (Kai, Vita, Cato) is
-- written into that record when the user approves, and the fact becomes a pointer to the row.
--
-- The first time an agent's record is on for a user, a one-off "sort my memory" pass suggests
-- moves for the facts they already have. structure_backfill remembers that it ran, so it runs
-- once per user and agent.

alter table memory_reviews drop constraint if exists memory_reviews_trigger_check;
alter table memory_reviews add constraint memory_reviews_trigger_check
  check (trigger in ('nightly','manual','backfill'));

alter table memory_proposals drop constraint if exists memory_proposals_kind_check;
alter table memory_proposals add constraint memory_proposals_kind_check
  check (kind in ('merge','confirm','retire','update','lesson','move'));

create table structure_backfill (
  user_id      uuid not null references users(id) on delete cascade,
  agent_key    varchar not null,
  ran_at       timestamptz not null default now(),
  -- How many move suggestions the pass made.
  suggestions  int not null default 0,
  primary key (user_id, agent_key)
);
