-- G18: background tasks. A big ask split into parts, worked through one part at a time as chat
-- turns in the task's own conversation, shown as a checklist under Tasks. Jizza asks before it
-- starts one; each stops at its time limit (default 2 hours) or its spend limit.
create table background_tasks (
  id               uuid primary key default gen_random_uuid(),
  user_id          uuid not null references users(id) on delete cascade,
  conversation_id  uuid references conversations(id) on delete set null,
  asked_in         uuid references conversations(id) on delete set null,
  title            varchar(200) not null,
  ask              text not null,
  status           varchar(16) not null default 'proposed'
                   check (status in ('proposed', 'running', 'paused', 'done', 'stuck', 'stopped', 'declined')),
  steps            jsonb not null default '[]'::jsonb,
  max_minutes      int not null default 120 check (max_minutes between 5 and 1440),
  spend_limit      numeric(12,4) not null default 2.0 check (spend_limit >= 0),
  spent            numeric(12,6) not null default 0,
  worked_minutes   numeric(10,2) not null default 0,
  notification_id  uuid,
  working_until    timestamptz,
  last_error       text,
  started_at       timestamptz,
  finished_at      timestamptz,
  created_at       timestamptz not null default now(),
  updated_at       timestamptz not null default now()
);
create index background_tasks_user_idx on background_tasks (user_id, created_at desc);
create index background_tasks_running_idx on background_tasks (status) where status = 'running';
