-- Module Builder (M4, docs/module-builder/plan.md): pages under an agent, built from fixed
-- components, bound to the person's own tools, and described by record types so Jizza
-- understands the data.

-- What one row of data is: fields, kinds, units, keys, tags. Either describes a tool's output
-- (source) or rows Jizza keeps itself (stores_rows).
create table record_type (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  agent_id uuid references agents(id) on delete set null,
  name varchar(80) not null,
  description varchar(500),
  fields jsonb not null default '[]',
  key_fields jsonb not null default '[]',
  tags jsonb not null default '[]',
  classification varchar(20) not null default 'INTERNAL',
  source jsonb,
  stores_rows boolean not null default false,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index record_type_user_idx on record_type (user_id);

-- Rows Jizza keeps for a record type with stores_rows (data that comes from no tool).
create table module_record (
  id uuid primary key default gen_random_uuid(),
  record_type_id uuid not null references record_type(id) on delete cascade,
  user_id uuid not null references users(id) on delete cascade,
  data jsonb not null,
  key_hash varchar(64),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index module_record_type_idx on module_record (record_type_id, created_at desc);
create unique index module_record_key_idx on module_record (record_type_id, key_hash) where key_hash is not null;

-- A named group of pages owned by one agent of one person. An organization can take it in
-- (org_status approved) only after its Owner or an Admin approves the request.
create table module (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  agent_id uuid not null references agents(id) on delete cascade,
  name varchar(80) not null,
  icon varchar(40),
  theme jsonb not null default '{}',
  position int not null default 0,
  org_id uuid references workspaces(id) on delete set null,
  org_status varchar(12),
  org_note varchar(300),
  org_requested_at timestamptz,
  org_reviewed_by uuid references users(id) on delete set null,
  org_reviewed_at timestamptz,
  built_by varchar(10) not null default 'user',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint module_org_status_check check (org_status is null or org_status in ('pending', 'approved', 'rejected')),
  constraint module_built_by_check check (built_by in ('user', 'jizza'))
);
create index module_user_agent_idx on module (user_id, agent_id);
create index module_org_idx on module (org_id) where org_id is not null;

-- One page of a module: a draft the builder edits and the published definition people see.
create table module_page (
  id uuid primary key default gen_random_uuid(),
  module_id uuid not null references module(id) on delete cascade,
  slug varchar(60) not null,
  title varchar(80) not null,
  position int not null default 0,
  draft jsonb not null default '{}',
  published jsonb,
  published_version int not null default 0,
  published_at timestamptz,
  updated_at timestamptz not null default now(),
  constraint module_page_slug_unique unique (module_id, slug)
);

-- Every publish, kept so a page can go back to an earlier version.
create table module_page_version (
  id uuid primary key default gen_random_uuid(),
  page_id uuid not null references module_page(id) on delete cascade,
  version int not null,
  definition jsonb not null,
  published_by uuid references users(id) on delete set null,
  published_at timestamptz not null default now(),
  constraint module_page_version_unique unique (page_id, version)
);
