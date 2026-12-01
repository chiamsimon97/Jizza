-- Organization Blueprints, Phase 0 (spec 4.1): the account's settings, its org tree, seats,
-- positions and levels, the names people go by inside it, and an append-only change log.
--
-- Blueprints owns the version block V100 to V119. Every table is prefixed org_ and carries
-- workspace_id. Every column that points at users is "on delete set null" with a name text beside
-- it, so a person who deletes their Jizza account leaves the organization's history intact under
-- the name the organization knew them by. (org_member_profile is keyed by the person and so goes
-- with them; it only ever holds their display data.)

create table org_settings (
  workspace_id uuid primary key references workspaces(id) on delete cascade,
  enabled_at timestamptz not null default now(),
  calendar jsonb not null default '{"tz":"Asia/Kolkata","days":[1,2,3,4,5],"start":"09:30","end":"18:30"}',
  members_agents_may_read boolean not null default true,
  members_agents_may_remember boolean not null default false,
  escalation jsonb not null default '{"queueUnclaimedPct":25,"reminderPct":75,"pastDuePct":100,"upPct":150}',
  job_prefix text not null default 'JOB' check (job_prefix ~ '^[A-Z][A-Z0-9]{1,7}$'),
  updated_at timestamptz not null default now(),
  version bigint not null default 0
);

create table org_level (
  id uuid primary key default gen_random_uuid(),
  workspace_id uuid not null references workspaces(id) on delete cascade,
  rank int not null check (rank >= 1),
  name varchar(60) not null,
  starting_scope varchar(8) not null check (starting_scope in ('org', 'subtree', 'unit', 'seat')),
  unique (workspace_id, rank)
);

create table org_unit (
  id uuid primary key default gen_random_uuid(),
  workspace_id uuid not null references workspaces(id) on delete cascade,
  parent_id uuid references org_unit(id),
  kind varchar(12) not null check (kind in
    ('company', 'household', 'division', 'department', 'team', 'squad', 'function', 'guild')),
  name varchar(100) not null,
  head_seat_id uuid,
  sort int not null default 0,
  -- The ids from the root down, each followed by a slash: '/<root>/<child>/<this>/'. A subtree is
  -- every unit whose path starts with this unit's path.
  path text not null,
  status varchar(8) not null default 'active' check (status in ('active', 'archived')),
  template_origin text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  version bigint not null default 0,
  -- Only the root has no parent, and only the root is a company or a household.
  check ((parent_id is null) = (kind in ('company', 'household')))
);
-- Exactly one root per account.
create unique index org_unit_one_root on org_unit (workspace_id) where parent_id is null;
create index org_unit_workspace_path_idx on org_unit (workspace_id, path text_pattern_ops);
create index org_unit_parent_idx on org_unit (parent_id);

create table org_position (
  id uuid primary key default gen_random_uuid(),
  workspace_id uuid not null references workspaces(id) on delete cascade,
  name varchar(100) not null,
  level_id uuid not null references org_level(id),
  scope varchar(8) not null check (scope in ('org', 'subtree', 'unit', 'seat')),
  -- [{"permission": "...", "scope": "..."}]; empty until Phase 1 gives positions their grants.
  grants jsonb not null default '[]',
  status varchar(8) not null default 'active' check (status in ('active', 'archived')),
  template_origin text,
  created_at timestamptz not null default now(),
  version bigint not null default 0
);
create unique index org_position_name_idx on org_position (workspace_id, lower(name)) where status = 'active';

create table org_seat (
  id uuid primary key default gen_random_uuid(),
  workspace_id uuid not null references workspaces(id) on delete cascade,
  unit_id uuid not null references org_unit(id),
  position_id uuid not null references org_position(id),
  title varchar(100) not null,
  reports_to_seat_id uuid references org_seat(id) on delete set null,
  holder_user_id uuid references users(id) on delete set null,
  holder_name varchar(100),
  planned_holder_name varchar(100),
  planned_holder_email citext,
  sort int not null default 0,
  status varchar(8) not null default 'active' check (status in ('active', 'archived')),
  template_origin text,
  version bigint not null default 0
);
create index org_seat_workspace_idx on org_seat (workspace_id, unit_id);
create index org_seat_holder_idx on org_seat (holder_user_id) where holder_user_id is not null;

alter table org_unit add constraint org_unit_head_seat_fk
  foreign key (head_seat_id) references org_seat(id) on delete set null;

create table org_member_profile (
  workspace_id uuid not null references workspaces(id) on delete cascade,
  user_id uuid not null references users(id) on delete cascade,
  display_name varchar(100) not null,
  photo_file_id uuid references files(id) on delete set null,
  display_title varchar(100),
  away_from date,
  away_to date,
  stand_in_user_id uuid references users(id) on delete set null,
  primary key (workspace_id, user_id)
);

create table org_change_log (
  id uuid primary key default gen_random_uuid(),
  workspace_id uuid not null references workspaces(id) on delete cascade,
  at timestamptz not null default now(),
  actor_user_id uuid references users(id) on delete set null,
  actor_name varchar(100) not null,
  kind varchar(40) not null,
  target text not null,
  before jsonb,
  after jsonb
);
create index org_change_log_workspace_idx on org_change_log (workspace_id, at desc);

-- Copied from fin_append_only (V56), with one more allowance. A direct change or removal is refused.
-- A cascade from deleting the account runs one level deeper and goes through, and so does the
-- foreign key's "set null" when a person deletes their Jizza account, provided it touches nothing
-- but actor_user_id (the name beside it stays).
create or replace function org_append_only() returns trigger language plpgsql as $$
begin
  if tg_op = 'DELETE' and pg_trigger_depth() > 1 then
    return old;
  end if;
  if tg_op = 'UPDATE' and pg_trigger_depth() > 1 and new.actor_user_id is null
     and (new.id, new.workspace_id, new.at, new.actor_name, new.kind, new.target, new.before, new.after)
         is not distinct from
         (old.id, old.workspace_id, old.at, old.actor_name, old.kind, old.target, old.before, old.after) then
    return new;
  end if;
  raise exception '% rows are never changed or removed', tg_table_name
    using errcode = 'check_violation';
end;
$$;

create trigger org_change_log_append_only before update or delete on org_change_log
  for each row execute function org_append_only();

-- A request to join can be sent for a seat: accepting it seats the person at once. Decline, revoke
-- and expiry need no extra step, because a seat is "invited" only while such a request is pending.
alter table workspace_invitations add column seat_id uuid references org_seat(id) on delete set null;
create index workspace_invitations_seat_idx on workspace_invitations (seat_id) where seat_id is not null;
