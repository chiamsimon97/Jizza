-- Organization Blueprints, Phase 4 (spec 4.4): the log of installed template packs and the
-- repeats of blueprints.
--
-- A pack is a reviewed file in the code; installing it copies it into this account's own tables
-- with template_origin set, so nothing here points back at the pack. The install row only keeps
-- what was done, for the post-install checklist and for merge runs.

create table org_template_install (
  id uuid primary key default gen_random_uuid(),
  workspace_id uuid not null references workspaces(id) on delete cascade,
  pack_key varchar(40) not null,
  pack_version int not null check (pack_version >= 1),
  mode varchar(8) not null check (mode in ('empty', 'merge')),
  installed_by_user_id uuid references users(id) on delete set null,
  installed_at timestamptz not null default now(),
  -- counts created, items skipped, stages left as "choose a unit"
  report jsonb not null default '{}'
);
create index org_template_install_workspace_idx on org_template_install (workspace_id, installed_at desc);

-- A saved start form posted on a schedule from a named seat (spec 2.6). The job is posted by the
-- clock job at the first working moment of the day that next_at names.
create table org_blueprint_repeat (
  id uuid primary key default gen_random_uuid(),
  workspace_id uuid not null references workspaces(id) on delete cascade,
  blueprint_id uuid not null references org_blueprint(id) on delete cascade,
  title varchar(200) not null,
  -- field key -> value; a date field may be {"daysAfterPosting": N}
  start_values jsonb not null default '{}',
  from_seat_id uuid not null references org_seat(id),
  -- {"every": "daily" | "weekly" | "monthly", "day": 1-7 for weekly (Monday = 1), 1-31 for monthly}
  schedule jsonb not null,
  next_at timestamptz,
  is_on boolean not null default false,
  last_posted_at timestamptz,
  template_origin text,
  created_by_user_id uuid references users(id) on delete set null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  version bigint not null default 0
);
create index org_blueprint_repeat_workspace_idx on org_blueprint_repeat (workspace_id, blueprint_id);
create index org_blueprint_repeat_due_idx on org_blueprint_repeat (next_at) where is_on;
