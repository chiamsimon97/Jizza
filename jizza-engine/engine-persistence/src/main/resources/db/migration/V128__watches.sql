-- G29: watches. A watch sits on an agent and looks at each new item a "When something new
-- arrives" check finds: fixed rules filter first, then the AI picks one of the actions the person
-- allowed (tell, draft, workflow, brief) and says why. A watch can only start workflows listed here.
create table watches (
  id               uuid primary key default gen_random_uuid(),
  user_id          uuid not null references users(id) on delete cascade,
  agent_id         uuid references agents(id) on delete set null,
  name             varchar(120) not null,
  mcp_trigger_id   uuid not null references mcp_triggers(id) on delete cascade,
  rules            jsonb not null default '[]'::jsonb,
  instructions     text not null default '',
  actions          jsonb not null default '["tell","brief"]'::jsonb,
  workflow_ids     jsonb not null default '[]'::jsonb,
  send_tool        varchar(200),
  send_args        jsonb,
  monthly_limit    numeric(12,4) not null default 1.0 check (monthly_limit >= 0),
  enabled          boolean not null default true,
  limit_noted_for  date,
  last_decided_at  timestamptz,
  created_at       timestamptz not null default now(),
  updated_at       timestamptz not null default now()
);
create index watches_trigger_idx on watches (mcp_trigger_id) where enabled;
create index watches_user_idx on watches (user_id);

create table watch_decisions (
  id               uuid primary key default gen_random_uuid(),
  watch_id         uuid not null references watches(id) on delete cascade,
  user_id          uuid not null references users(id) on delete cascade,
  item_id          varchar(400),
  item             jsonb,
  summary          text not null default '',
  action           varchar(16) not null
                   check (action in ('tell', 'draft', 'workflow', 'brief', 'ignore', 'skipped')),
  why              text not null default '',
  message          text,
  draft            text,
  workflow_id      uuid,
  notification_id  uuid,
  status           varchar(16) not null default 'done'
                   check (status in ('done', 'waiting', 'sending', 'sent', 'declined', 'failed')),
  error            text,
  created_at       timestamptz not null default now()
);
create index watch_decisions_watch_idx on watch_decisions (watch_id, created_at desc);
create unique index watch_decisions_notification_idx on watch_decisions (notification_id)
  where notification_id is not null;
