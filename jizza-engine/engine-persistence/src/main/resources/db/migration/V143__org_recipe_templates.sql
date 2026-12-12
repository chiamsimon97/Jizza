-- Organization recipe templates: an organization shares a recipe as a definition, never into a
-- member's agent directly. A member who adds one gets a personal copy (recipes.source = 'org',
-- template_id, template_version) and chooses whether to take each later version. Same pattern as
-- agent templates (V14).
create table org_recipe_templates (
  id             uuid primary key default gen_random_uuid(),
  workspace_id   uuid not null references workspaces(id) on delete cascade,
  name           varchar(120) not null,
  when_to_use    text not null,
  steps          text not null,
  answer_format  text,
  apps           jsonb not null default '[]'::jsonb,
  version        int not null default 1,
  published      boolean not null default false,
  created_by     uuid references users(id) on delete set null,
  created_at     timestamptz not null default now(),
  updated_at     timestamptz not null default now()
);
create index org_recipe_templates_ws_idx on org_recipe_templates (workspace_id);

alter table recipes
  add constraint recipes_template_fk foreign key (template_id)
  references org_recipe_templates(id) on delete set null;
