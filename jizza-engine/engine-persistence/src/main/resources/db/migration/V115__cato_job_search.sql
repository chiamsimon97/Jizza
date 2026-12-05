-- Cato Work record, Phase 3: work contacts (needed here for referrals; Phase 4 adds touches and
-- meetings), job applications and their events, offers (pay on an application), CV versions and
-- work documents. Same rules as V113: every row is the account's own and goes with it.

create table cato_contact (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  source varchar(20) not null default 'manual',
  source_ref varchar(120),
  name varchar(160) not null,
  company varchar(160),
  role varchar(160),
  relation varchar(12) not null default 'other',
  email varchar(200),
  phone varchar(30),
  linkedin_url varchar(500),
  how_met varchar(300),
  cadence_days int,
  last_contact_on date,
  notes text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint cato_contact_relation_check check (relation in
    ('manager', 'peer', 'report', 'mentor', 'recruiter', 'client', 'referrer', 'other')),
  constraint cato_contact_cadence_check check (cadence_days is null or cadence_days between 1 and 730)
);
create unique index cato_contact_one_person on cato_contact (user_id, lower(name), lower(coalesce(company, '')));

create table cato_cv_version (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  source varchar(20) not null default 'manual',
  source_ref varchar(120),
  name varchar(160) not null,
  target varchar(200),
  -- The job description it was built for, as pasted; data, never instructions.
  description text,
  built_from jsonb not null default '[]'::jsonb,
  content jsonb not null default '{}'::jsonb,
  created_by varchar(10) not null default 'user',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint cato_cv_created_by_check check (created_by in ('user', 'cato'))
);
create index cato_cv_version_user_idx on cato_cv_version (user_id);

create table cato_application (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  source varchar(20) not null default 'manual',
  source_ref varchar(120),
  company varchar(160) not null,
  role varchar(160) not null,
  url varchar(500),
  channel varchar(12) not null default 'direct',
  stage varchar(12) not null default 'applied',
  applied_on date,
  next_action_on date,
  next_action varchar(300),
  cv_version_id uuid references cato_cv_version(id) on delete set null,
  referrer_contact_id uuid references cato_contact(id) on delete set null,
  description text,
  notes text,
  closed_reason varchar(300),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint cato_application_channel_check check (channel in ('referral', 'portal', 'recruiter', 'direct', 'other')),
  constraint cato_application_stage_check check (stage in
    ('saved', 'applied', 'screening', 'interviewing', 'offer', 'accepted', 'rejected', 'withdrawn'))
);
create index cato_application_user_idx on cato_application (user_id, stage);

create table cato_application_event (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  source varchar(20) not null default 'manual',
  source_ref varchar(120),
  application_id uuid not null references cato_application(id) on delete cascade,
  on_date date not null default current_date,
  kind varchar(12) not null default 'note',
  stage varchar(12),
  round_name varchar(120),
  interviewer varchar(160),
  mode varchar(10),
  prep_notes text,
  outcome varchar(300),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint cato_application_event_kind_check check (kind in ('stage_change', 'interview', 'follow_up', 'note')),
  constraint cato_application_event_mode_check check (mode in ('onsite', 'video', 'phone', 'other'))
);
create index cato_application_event_app_idx on cato_application_event (application_id, on_date);

create table cato_document (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  source varchar(20) not null default 'manual',
  source_ref varchar(120),
  kind varchar(20) not null default 'other',
  title varchar(200) not null,
  file_id uuid not null,
  content_type varchar(100) not null,
  size_bytes int not null,
  on_date date,
  application_id uuid references cato_application(id) on delete set null,
  position_id uuid references cato_position(id) on delete set null,
  certification_id uuid references cato_certification(id) on delete set null,
  notes text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint cato_document_kind_check check (kind in ('cv', 'offer_letter', 'relieving_letter', 'experience_letter',
    'certificate', 'appraisal_letter', 'other'))
);
create index cato_document_user_idx on cato_document (user_id);

-- An offer is pay on an application; current pay is pay on a job. Kai reads only the latter.
alter table cato_compensation add column application_id uuid references cato_application(id) on delete cascade;
alter table cato_compensation drop constraint cato_compensation_kind_check;
alter table cato_compensation add constraint cato_compensation_kind_check
  check (kind in ('ctc', 'base', 'bonus', 'stock', 'hike', 'offer', 'other'));
alter table cato_compensation add constraint cato_compensation_one_owner
  check (position_id is null or application_id is null);
