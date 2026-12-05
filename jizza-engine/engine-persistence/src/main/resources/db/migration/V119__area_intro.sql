-- First-run intro slides on the Health, Portfolio and Work pages: whether each person finished or
-- skipped an area's intro, so it shows once. A missing row means the intro has not been seen.
create table area_intro (
  user_id uuid not null references users(id) on delete cascade,
  area varchar(20) not null,
  status varchar(10) not null,
  updated_at timestamptz not null default now(),
  primary key (user_id, area),
  constraint area_intro_area_check check (area in ('health', 'finance', 'professional')),
  constraint area_intro_status_check check (status in ('done', 'skipped'))
);
