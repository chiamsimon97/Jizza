-- Organization Blueprints, Phase 2 part 1 (spec 4.2): blueprints and their versions.
--
-- A blueprint is a drawn, versioned route owned by a unit (the root unit for a company blueprint).
-- A draft is a version row that is not published yet, at most one per blueprint; publishing freezes
-- it. A published version never changes, so running jobs keep the version they started on.

create table org_blueprint (
  id uuid primary key default gen_random_uuid(),
  workspace_id uuid not null references workspaces(id) on delete cascade,
  owner_unit_id uuid not null references org_unit(id),
  name varchar(100) not null,
  description text not null default '',
  kind varchar(8) not null check (kind in ('company', 'team', 'adhoc')),
  status varchar(10) not null default 'draft' check (status in ('draft', 'published', 'archived')),
  current_version int,
  number_prefix varchar(8) not null check (number_prefix ~ '^[A-Z][A-Z0-9]{1,7}$'),
  -- {"positions": [ids], "units": [ids], "everyoneInScope": bool}
  start_rule jsonb not null default '{"positions":[],"units":[],"everyoneInScope":false}',
  allow_confidential boolean not null default false,
  template_origin text,
  created_by_user_id uuid references users(id) on delete set null,
  created_by_name varchar(100) not null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  version bigint not null default 0,
  check ((status = 'published') = (current_version is not null) or status = 'archived')
);
create unique index org_blueprint_name_idx on org_blueprint (workspace_id, lower(name)) where status <> 'archived';
create index org_blueprint_unit_idx on org_blueprint (workspace_id, owner_unit_id);

create table org_blueprint_version (
  id uuid primary key default gen_random_uuid(),
  workspace_id uuid not null references workspaces(id) on delete cascade,
  blueprint_id uuid not null references org_blueprint(id) on delete cascade,
  version int not null check (version >= 1),
  graph jsonb not null default '{"nodes":[],"edges":[]}',
  start_form jsonb not null default '[]',
  hand_back jsonb not null default '[]',
  -- clocks and notice points (Phase 3)
  defaults jsonb not null default '{}',
  published_at timestamptz,
  published_by_user_id uuid references users(id) on delete set null,
  published_by_name varchar(100),
  check_report jsonb,
  updated_at timestamptz not null default now(),
  unique (blueprint_id, version),
  check ((published_at is null) = (published_by_name is null))
);
-- At most one draft per blueprint.
create unique index org_blueprint_one_draft on org_blueprint_version (blueprint_id) where published_at is null;
create index org_blueprint_version_workspace_idx on org_blueprint_version (workspace_id, blueprint_id);

-- A published version is frozen: nothing about it changes, and it is removed only with its blueprint
-- or account (a cascade runs one level deeper).
create or replace function org_version_frozen() returns trigger language plpgsql as $$
begin
  if old.published_at is not null then
    if tg_op = 'DELETE' and pg_trigger_depth() > 1 then
      return old;
    end if;
    if tg_op = 'UPDATE' and pg_trigger_depth() > 1 and new.published_by_user_id is null
       and (new.id, new.workspace_id, new.blueprint_id, new.version, new.graph, new.start_form, new.hand_back,
            new.defaults, new.published_at, new.published_by_name, new.check_report)
           is not distinct from
           (old.id, old.workspace_id, old.blueprint_id, old.version, old.graph, old.start_form, old.hand_back,
            old.defaults, old.published_at, old.published_by_name, old.check_report) then
      return new;
    end if;
    raise exception 'a published blueprint version is never changed or removed'
      using errcode = 'check_violation';
  end if;
  if tg_op = 'DELETE' then return old; end if;
  return new;
end;
$$;

create trigger org_blueprint_version_frozen before update or delete on org_blueprint_version
  for each row execute function org_version_frozen();
