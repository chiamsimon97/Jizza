-- Recipes learn (from the Hermes ideas evaluation): every change is a numbered version that can be
-- restored, and a recipe says where it came from: written by the person, suggested by the nightly
-- memory review (and approved by the person), or copied from an organization's recipe template.
-- A locked recipe is never changed by a suggestion or a template update; the person still edits it.
alter table recipes
  add column version          int not null default 1,
  add column source           varchar(16) not null default 'person'
                              check (source in ('person', 'review', 'org')),
  add column locked           boolean not null default false,
  add column template_id      uuid,
  add column template_version int;

create table recipe_versions (
  id             uuid primary key default gen_random_uuid(),
  recipe_id      uuid not null references recipes(id) on delete cascade,
  version        int not null,
  name           varchar(120) not null,
  when_to_use    text not null,
  steps          text not null,
  answer_format  text,
  apps           jsonb not null default '[]'::jsonb,
  source         varchar(16) not null,
  reason         text,
  created_at     timestamptz not null default now(),
  unique (recipe_id, version)
);

-- Every recipe made before this keeps its current text as version 1.
insert into recipe_versions (recipe_id, version, name, when_to_use, steps, answer_format, apps, source, reason, created_at)
select id, 1, name, when_to_use, steps, answer_format, apps, 'person', null, updated_at from recipes;
