-- G27: "When something new arrives" for MCP apps. Jizza calls a read-only tool of a connected
-- MCP server on a timer, keeps the ids it has seen, and starts the chosen workflows once per new
-- item, the way a polling service trigger does for an API.
create table mcp_triggers (
  id                    uuid primary key default gen_random_uuid(),
  user_id               uuid not null references users(id) on delete cascade,
  server_id             uuid not null references mcp_servers(id) on delete cascade,
  label                 varchar(120) not null,
  tool                  varchar(200) not null,
  arguments             jsonb not null default '{}'::jsonb,
  items_path            varchar(200),
  id_field              varchar(200),
  poll_interval_minutes int not null default 5 check (poll_interval_minutes between 1 and 1440),
  enabled               boolean not null default true,
  seen_ids              jsonb not null default '[]'::jsonb,
  last_polled_at        timestamptz,
  last_error            text,
  last_found            int not null default 0,
  created_at            timestamptz not null default now()
);
create index mcp_triggers_user_idx on mcp_triggers (user_id);

alter table workflows add column mcp_trigger_id uuid references mcp_triggers(id) on delete set null;
create index workflows_mcp_trigger_idx on workflows (mcp_trigger_id) where mcp_trigger_id is not null;
