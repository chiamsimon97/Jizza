-- Organization mode, phase 3: an organization lends one of its own connections (an MCP server or an
-- API connector in the Organization account) to a position, or to every member. A member's own
-- agents may then use it, but only for that organization's Jobs, and the org decides whether a call
-- that changes something must be approved by the member first.
create table org_connection_lends (
  id uuid primary key default gen_random_uuid(),
  workspace_id uuid not null references workspaces(id) on delete cascade,
  kind varchar(10) not null,
  source_id uuid not null,
  -- Null: every member of the organization.
  position_id uuid references org_position(id) on delete cascade,
  -- The tool or action names lent; an empty list lends all of the source's switched-on ones.
  tools jsonb not null default '[]',
  ask_first boolean not null default true,
  lent_by uuid references users(id) on delete set null,
  created_at timestamptz not null default now(),
  constraint org_connection_lends_kind_check check (kind in ('mcp', 'api'))
);
create index org_connection_lends_ws_idx on org_connection_lends (workspace_id);
