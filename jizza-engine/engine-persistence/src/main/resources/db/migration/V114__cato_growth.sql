-- Cato Work record, Phase 2: projects, achievements (the brag log), career goals with milestones
-- and check-ins, learning, reviews and feedback; Cato's settings and the log of reminders sent.
-- Same rules as V113: every row is the account's own and goes with it.

create table cato_project (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  source varchar(20) not null default 'manual',
  source_ref varchar(120),
  name varchar(200) not null,
  role varchar(160),
  -- The job it was done in; null for a personal project.
  position_id uuid references cato_position(id) on delete set null,
  personal boolean not null default false,
  start_month date,
  end_month date,
  description text,
  outcome text,
  links jsonb not null default '[]'::jsonb,
  skills jsonb not null default '[]'::jsonb,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint cato_project_dates_check check (end_month is null or start_month is null or end_month >= start_month)
);
create index cato_project_user_idx on cato_project (user_id);

create table cato_achievement (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  source varchar(20) not null default 'manual',
  source_ref varchar(120),
  on_date date not null default current_date,
  title varchar(300) not null,
  detail text,
  metric_text varchar(300),
  from_whom varchar(160),
  position_id uuid references cato_position(id) on delete set null,
  project_id uuid references cato_project(id) on delete set null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index cato_achievement_user_idx on cato_achievement (user_id, on_date);

create table cato_goal (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  source varchar(20) not null default 'manual',
  source_ref varchar(120),
  title varchar(300) not null,
  kind varchar(12) not null default 'role',
  target_date date,
  status varchar(10) not null default 'active',
  why text,
  -- Target skills by name; the gap view reads them against the skills list.
  skills jsonb not null default '[]'::jsonb,
  target_level varchar(10) not null default 'strong',
  met_on date,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint cato_goal_kind_check check (kind in ('role', 'skill', 'learning', 'network', 'other')),
  constraint cato_goal_status_check check (status in ('active', 'met', 'dropped')),
  constraint cato_goal_level_check check (target_level in ('learning', 'working', 'strong', 'expert'))
);
create index cato_goal_user_idx on cato_goal (user_id);

create table cato_goal_milestone (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  source varchar(20) not null default 'manual',
  source_ref varchar(120),
  goal_id uuid not null references cato_goal(id) on delete cascade,
  title varchar(300) not null,
  due_on date,
  done_on date,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index cato_goal_milestone_goal_idx on cato_goal_milestone (goal_id);

create table cato_goal_checkin (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  source varchar(20) not null default 'manual',
  source_ref varchar(120),
  goal_id uuid not null references cato_goal(id) on delete cascade,
  on_date date not null default current_date,
  note text,
  progress_pct int,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint cato_goal_checkin_pct_check check (progress_pct is null or progress_pct between 0 and 100)
);
create index cato_goal_checkin_goal_idx on cato_goal_checkin (goal_id, on_date);

create table cato_learning_item (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  source varchar(20) not null default 'manual',
  source_ref varchar(120),
  kind varchar(10) not null default 'course',
  title varchar(300) not null,
  provider varchar(160),
  url varchar(500),
  status varchar(10) not null default 'planned',
  progress_pct int,
  started_on date,
  finished_on date,
  goal_id uuid references cato_goal(id) on delete set null,
  skills jsonb not null default '[]'::jsonb,
  -- What it cost, as words only: money lives with Kai.
  cost_note varchar(200),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint cato_learning_kind_check check (kind in ('course', 'book', 'talk', 'other')),
  constraint cato_learning_status_check check (status in ('planned', 'doing', 'done', 'dropped')),
  constraint cato_learning_pct_check check (progress_pct is null or progress_pct between 0 and 100)
);
create index cato_learning_user_idx on cato_learning_item (user_id);

create table cato_review (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  source varchar(20) not null default 'manual',
  source_ref varchar(120),
  kind varchar(20) not null default 'feedback_received',
  period_from date,
  period_to date,
  on_date date not null default current_date,
  person_name varchar(160),
  rating_text varchar(160),
  strengths text,
  to_improve text,
  notes text,
  goals_agreed jsonb not null default '[]'::jsonb,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint cato_review_kind_check check (kind in ('appraisal', 'one_on_one', 'feedback_received', 'feedback_given')),
  constraint cato_review_period_check check (period_to is null or period_from is null or period_to >= period_from)
);
create index cato_review_user_idx on cato_review (user_id, on_date);

-- Cato's settings, one row per changed key; a key with no row reads its default.
create table cato_config (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  key varchar(80) not null,
  value jsonb not null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint cato_config_one_key unique (user_id, key)
);

-- What the daily job already reminded about, so a reminder is sent once.
create table cato_reminder_sent (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  kind varchar(30) not null,
  ref_id uuid not null,
  due_key varchar(20) not null,
  sent_at timestamptz not null default now(),
  constraint cato_reminder_sent_once unique (user_id, kind, ref_id, due_key)
);
