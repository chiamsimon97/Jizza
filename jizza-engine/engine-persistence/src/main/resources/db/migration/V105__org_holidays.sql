-- Organization Blueprints, Phase 3 part 2 (spec 2.9): the owner's holiday list for the working calendar.
-- Jizza ships none: the list starts empty. org_stage_run.next_notice_at and notices_sent came with V103.
create table org_holiday (
  id uuid primary key default gen_random_uuid(),
  workspace_id uuid not null references workspaces(id) on delete cascade,
  day date not null,
  name varchar(100) not null default '',
  unique (workspace_id, day)
);
