-- Organization Blueprints, Phase 2 part 2 (spec 4.3): jobs, their stage runs, events, comments and files.
--
-- "job" is taken: V7 made a chat job queue. Every table here is prefixed org_. A job belongs to an
-- organization, not a person: a person who deletes their Jizza account leaves the job, its events
-- and its files in place, under the name the organization knew them by.

create table org_job_counter (
  workspace_id uuid not null references workspaces(id) on delete cascade,
  prefix varchar(8) not null,
  next_number int not null default 1,
  primary key (workspace_id, prefix)
);

create table org_job (
  id uuid primary key default gen_random_uuid(),
  workspace_id uuid not null references workspaces(id) on delete cascade,
  number_text varchar(20) not null,
  blueprint_id uuid not null references org_blueprint(id),
  blueprint_version int not null,
  parent_job_id uuid references org_job(id),
  parent_stage_run_id uuid,
  title varchar(200) not null,
  brief text not null default '',
  priority varchar(8) not null default 'normal' check (priority in ('low', 'normal', 'high', 'urgent')),
  wanted_by date,
  confidential boolean not null default false,
  status varchar(10) not null default 'open' check (status in ('open', 'done', 'cancelled')),
  start_values jsonb not null default '{}',
  -- Every field handed back so far.
  record jsonb not null default '{}',
  -- Runtime state: which lines have finished or died, and each Choose path's decision.
  tokens jsonb not null default '{}',
  rework_count int not null default 0,
  posted_by_user_id uuid references users(id) on delete set null,
  posted_by_name varchar(100) not null,
  posted_from_seat_id uuid references org_seat(id) on delete set null,
  closed_reason varchar(20) check (closed_reason in ('declined', 'duplicate', 'withdrawn', 'other', 'parent_cancelled')),
  closed_note text,
  duplicate_of_job_id uuid references org_job(id),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  closed_at timestamptz,
  version bigint not null default 0,
  unique (workspace_id, number_text),
  check ((status = 'open') = (closed_at is null))
);
create index org_job_status_idx on org_job (workspace_id, status);
create index org_job_blueprint_idx on org_job (blueprint_id, blueprint_version);
create index org_job_parent_idx on org_job (parent_job_id) where parent_job_id is not null;

create table org_job_participant (
  workspace_id uuid not null references workspaces(id) on delete cascade,
  job_id uuid not null references org_job(id) on delete cascade,
  user_id uuid not null references users(id) on delete cascade,
  reason varchar(8) not null check (reason in ('posted', 'assigned', 'added', 'watcher')),
  added_at timestamptz not null default now(),
  primary key (job_id, user_id, reason)
);
create index org_job_participant_user_idx on org_job_participant (user_id);

create table org_stage_run (
  id uuid primary key default gen_random_uuid(),
  workspace_id uuid not null references workspaces(id) on delete cascade,
  job_id uuid not null references org_job(id) on delete cascade,
  node_id varchar(80) not null,
  node_kind varchar(5) not null check (node_kind in ('stage', 'gate')),
  node_label varchar(200) not null,
  attempt int not null check (attempt >= 1),
  unit_id uuid not null references org_unit(id),
  seat_id uuid references org_seat(id) on delete set null,
  assignee_user_id uuid references users(id) on delete set null,
  assignee_name varchar(100),
  acting_for_user_id uuid references users(id) on delete set null,
  -- queued: waiting in a unit's queue; waiting: assigned, not started; active: started.
  status varchar(10) not null check (status in ('waiting', 'queued', 'active', 'done', 'sent_back', 'skipped', 'cancelled')),
  -- For a queued stage: {"unitId": ..., "includeBelow": bool, "positionIds": [...]} who may claim it.
  queue jsonb,
  entered_at timestamptz not null default now(),
  started_at timestamptz,
  due_at timestamptz,
  next_notice_at timestamptz,
  done_at timestamptz,
  returns jsonb not null default '{}',
  returns_draft boolean not null default false,
  checklist jsonb not null default '[]',
  child_job_id uuid references org_job(id),
  handover_note text,
  notices_sent text[] not null default '{}',
  version bigint not null default 0,
  unique (job_id, node_id, attempt)
);
create index org_stage_run_assignee_idx on org_stage_run (assignee_user_id, status);
create index org_stage_run_job_idx on org_stage_run (job_id);
create index org_stage_run_notice_idx on org_stage_run (next_notice_at) where status in ('active', 'queued', 'waiting');
create index org_stage_run_queue_idx on org_stage_run (workspace_id, unit_id) where status = 'queued';

alter table org_job add constraint org_job_parent_stage_run_fk
  foreign key (parent_stage_run_id) references org_stage_run(id) on delete set null;

create table org_job_event (
  id uuid primary key default gen_random_uuid(),
  workspace_id uuid not null references workspaces(id) on delete cascade,
  job_id uuid not null references org_job(id) on delete cascade,
  at timestamptz not null default now(),
  actor_user_id uuid references users(id) on delete set null,
  actor_name varchar(100) not null,
  kind varchar(40) not null,
  stage_run_id uuid references org_stage_run(id) on delete set null,
  payload jsonb not null default '{}'
);
create index org_job_event_job_idx on org_job_event (job_id, at);

create table org_job_comment (
  id uuid primary key default gen_random_uuid(),
  workspace_id uuid not null references workspaces(id) on delete cascade,
  job_id uuid not null references org_job(id) on delete cascade,
  stage_run_id uuid references org_stage_run(id) on delete set null,
  author_user_id uuid references users(id) on delete set null,
  author_name varchar(100) not null,
  body text not null,
  mentions uuid[] not null default '{}',
  created_at timestamptz not null default now()
);
create index org_job_comment_job_idx on org_job_comment (job_id, created_at);

-- A job file belongs to the organization: its row keeps workspace_id, and survives its uploader.
alter table files add column workspace_id uuid references workspaces(id) on delete cascade;
alter table files alter column user_id drop not null;
alter table files drop constraint files_user_id_fkey;
alter table files add constraint files_user_id_fkey foreign key (user_id) references users(id) on delete set null;
alter table files add constraint files_owner_check check (user_id is not null or workspace_id is not null);
-- A person's own files still go with them; only an organization's survive their uploader.
create or replace function files_forget_personal() returns trigger language plpgsql as $$
begin
  delete from files where user_id = old.id and workspace_id is null;
  return old;
end;
$$;
create trigger files_forget_personal before delete on users
  for each row execute function files_forget_personal();

create table org_job_file (
  workspace_id uuid not null references workspaces(id) on delete cascade,
  job_id uuid not null references org_job(id) on delete cascade,
  file_id uuid not null references files(id) on delete cascade,
  stage_run_id uuid references org_stage_run(id) on delete set null,
  added_by_user_id uuid references users(id) on delete set null,
  added_by_name varchar(100) not null,
  added_at timestamptz not null default now(),
  primary key (job_id, file_id)
);

-- Events and comments are never edited or removed. A cascade from deleting the account goes through,
-- and so does the foreign key's "set null" when a person deletes their Jizza account, provided it
-- touches nothing but the person's id (the name beside it stays).
create or replace function org_no_edit() returns trigger language plpgsql as $$
declare
  person text;
begin
  if tg_op = 'DELETE' and pg_trigger_depth() > 1 then
    return old;
  end if;
  person := case tg_table_name when 'org_job_comment' then 'author_user_id' else 'actor_user_id' end;
  if tg_op = 'UPDATE' and pg_trigger_depth() > 1
     and (to_jsonb(new) - person - 'stage_run_id') = (to_jsonb(old) - person - 'stage_run_id') then
    return new;
  end if;
  raise exception '% rows are never changed or removed', tg_table_name
    using errcode = 'check_violation';
end;
$$;

create trigger org_job_event_no_edit before update or delete on org_job_event
  for each row execute function org_no_edit();
create trigger org_job_comment_no_edit before update or delete on org_job_comment
  for each row execute function org_no_edit();
