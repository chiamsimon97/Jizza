-- Blueprint gap 2: a connected app is not a grant to every agent. A member chooses which of their own
-- agents may use each app an organization lends them. No row: only the member's Jizza may use it;
-- a row with an empty list: none of their agents.
create table lent_app_agents (
  user_id uuid not null references users(id) on delete cascade,
  workspace_id uuid not null references workspaces(id) on delete cascade,
  kind varchar(10) not null,
  source_id uuid not null,
  agent_ids jsonb not null default '[]',
  updated_at timestamptz not null default now(),
  primary key (user_id, workspace_id, kind, source_id),
  constraint lent_app_agents_kind_check check (kind in ('mcp', 'api'))
);
