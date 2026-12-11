-- G14: recipes under each agent, for open-ended work (a meeting brief) that is not a fixed
-- workflow: when to use it, the steps in words, the answer's format and the apps it should use.
-- The agent follows the matching one and says so; a recipe that never changes can become a
-- workflow.
create table recipes (
  id             uuid primary key default gen_random_uuid(),
  user_id        uuid not null references users(id) on delete cascade,
  agent_id       uuid not null references agents(id) on delete cascade,
  name           varchar(120) not null,
  when_to_use    text not null,
  steps          text not null,
  answer_format  text,
  apps           jsonb not null default '[]'::jsonb,
  enabled        boolean not null default true,
  uses           int not null default 0,
  last_used_at   timestamptz,
  created_at     timestamptz not null default now(),
  updated_at     timestamptz not null default now()
);
create index recipes_agent_idx on recipes (agent_id) where enabled;
