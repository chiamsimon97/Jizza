-- Organization Blueprints, Phase 5 part 2 (spec 2.12): short notes a person pins to a unit.
-- Written by people only, never learned by an agent; read by members with a seat in the unit or scope over it.
create table org_unit_note (
  id uuid primary key default gen_random_uuid(),
  workspace_id uuid not null references workspaces(id) on delete cascade,
  unit_id uuid not null references org_unit(id) on delete cascade,
  body varchar(1000) not null,
  author_user_id uuid references users(id) on delete set null,
  author_name varchar(120) not null default '',
  created_at timestamptz not null default now()
);
create index org_unit_note_unit_idx on org_unit_note (workspace_id, unit_id, created_at desc);
