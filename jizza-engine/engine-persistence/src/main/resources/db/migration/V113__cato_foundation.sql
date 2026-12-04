-- Cato Work record, Phase 1: profile, jobs (with title changes and pay), education, skills and
-- certifications. One person's own career: every row belongs to the account (user_id) and goes
-- with it on a hard delete. Nothing is reachable while jizza.professional.enabled is off.
--
-- Columns every Cato table shares: id, user_id, source (manual, chat, import, review), source_ref
-- (the chat message or import a row came from), created_at, updated_at.
-- Skills used in a job, project or certificate are kept as a list of names on that row ("skills");
-- the skills map reads them by name, so no link table is needed.

create table cato_profile (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  source varchar(20) not null default 'manual',
  source_ref varchar(120),
  headline varchar(160),
  summary text,
  location varchar(120),
  links jsonb not null default '[]'::jsonb,
  languages jsonb not null default '[]'::jsonb,
  roles_wanted jsonb not null default '[]'::jsonb,
  locations_wanted jsonb not null default '[]'::jsonb,
  work_mode varchar(12),
  notice_period_days int,
  setup_marks jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint cato_profile_one_per_user unique (user_id),
  constraint cato_profile_work_mode_check check (work_mode in ('office', 'hybrid', 'remote', 'any')),
  constraint cato_profile_notice_check check (notice_period_days is null or notice_period_days between 0 and 365)
);

create table cato_position (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  source varchar(20) not null default 'manual',
  source_ref varchar(120),
  employer varchar(160) not null,
  title varchar(160) not null,
  employment_type varchar(16) not null default 'full_time',
  location varchar(120),
  work_mode varchar(12),
  start_month date,
  end_month date,
  team varchar(160),
  manager_name varchar(120),
  summary text,
  bullets jsonb not null default '[]'::jsonb,
  skills jsonb not null default '[]'::jsonb,
  -- A title change inside one employer is a child of the job it followed.
  parent_position_id uuid references cato_position(id) on delete set null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint cato_position_type_check check (employment_type in
    ('full_time', 'part_time', 'contract', 'internship', 'freelance', 'other')),
  constraint cato_position_work_mode_check check (work_mode in ('office', 'hybrid', 'remote')),
  constraint cato_position_dates_check check (end_month is null or start_month is null or end_month >= start_month)
);
create index cato_position_user_idx on cato_position (user_id, start_month);

-- Pay is confirmed by the user on a form before it is saved (Chiam, 4 Dec 2026). Kai reads the
-- current CTC as income; Cato owns it.
create table cato_compensation (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  source varchar(20) not null default 'manual',
  source_ref varchar(120),
  position_id uuid references cato_position(id) on delete cascade,
  kind varchar(12) not null default 'ctc',
  amount numeric(14, 2) not null,
  currency varchar(3) not null default 'INR',
  effective_from date,
  note varchar(300),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint cato_compensation_kind_check check (kind in ('ctc', 'base', 'bonus', 'stock', 'hike', 'other')),
  constraint cato_compensation_amount_check check (amount >= 0)
);
create index cato_compensation_user_idx on cato_compensation (user_id);

create table cato_education (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  source varchar(20) not null default 'manual',
  source_ref varchar(120),
  institute varchar(200) not null,
  degree varchar(160),
  field varchar(160),
  start_year int,
  end_year int,
  grade_text varchar(60),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint cato_education_years_check check (end_year is null or start_year is null or end_year >= start_year)
);
create index cato_education_user_idx on cato_education (user_id);

create table cato_skill (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  source varchar(20) not null default 'manual',
  source_ref varchar(120),
  name varchar(80) not null,
  normalized_name varchar(80) not null,
  skill_group varchar(12) not null default 'other',
  level varchar(10),
  top boolean not null default false,
  last_used_month date,
  note varchar(300),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint cato_skill_one_name unique (user_id, normalized_name),
  constraint cato_skill_group_check check (skill_group in
    ('language', 'framework', 'tool', 'platform', 'domain', 'soft', 'other')),
  constraint cato_skill_level_check check (level in ('learning', 'working', 'strong', 'expert'))
);

create table cato_certification (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  source varchar(20) not null default 'manual',
  source_ref varchar(120),
  name varchar(200) not null,
  issuer varchar(160),
  credential_id varchar(120),
  url varchar(500),
  issued_on date,
  expires_on date,
  status varchar(12) not null default 'active',
  skills jsonb not null default '[]'::jsonb,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint cato_certification_status_check check (status in ('active', 'in_progress', 'expired', 'lapsed')),
  constraint cato_certification_dates_check check (expires_on is null or issued_on is null or expires_on >= issued_on)
);
create index cato_certification_user_idx on cato_certification (user_id);

-- Cato's built-in agent learns about the Work record (spec 7). An agent the user renamed or rewrote
-- keeps its own words: the area changes only where it is still the original, and the paragraph is
-- added once.
update agents set description = 'Work: career record, CV, skills, certifications, projects, goals, reviews, job search, work contacts, meetings and email drafts.'
where key = 'professional' and not is_custom
  and description = 'Work: calendar, meetings, email drafts, documents, deadlines.';

update agents set system_prompt = system_prompt || E'\n\nYou keep the user''s Work record (the Work page): profile, jobs, pay, education, skills and certifications. When the user tells you one of these, save it with cato_save (they see a chip with Undo), or show the form with cato_show_form when they want to fill it in themselves. Pay is always confirmed by the user on a form. Read the record with cato_find before you answer about their career; never invent a fact about the user, a job, a date or a skill they did not give.\n'
where key = 'professional' and not is_custom and position('Work record' in system_prompt) = 0;
