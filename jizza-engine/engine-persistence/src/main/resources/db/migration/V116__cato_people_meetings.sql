-- Cato Work record, Phase 4: a log of times the user was in touch with a work contact, and work
-- meetings (from the user's calendar connector, times and attendees only, or added by hand) with
-- the user's own agenda, notes, decisions and action items. Same rules as V113.

create table cato_contact_touch (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  source varchar(20) not null default 'manual',
  source_ref varchar(120),
  contact_id uuid not null references cato_contact(id) on delete cascade,
  on_date date not null default current_date,
  kind varchar(10) not null default 'meeting',
  note text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint cato_touch_kind_check check (kind in ('meeting', 'call', 'message', 'email', 'other'))
);
create index cato_contact_touch_user_idx on cato_contact_touch (user_id, contact_id);

create table cato_meeting (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  source varchar(20) not null default 'manual',
  source_ref varchar(120),
  -- The connector the meeting came from and its event id there; both null for one added by hand.
  calendar_source varchar(60),
  external_id varchar(300),
  title varchar(300) not null,
  starts_at timestamptz not null,
  ends_at timestamptz,
  -- [{name, email, contactId}] as the calendar lists them, contactId when matched.
  attendees jsonb not null default '[]'::jsonb,
  agenda text,
  notes text,
  decisions jsonb not null default '[]'::jsonb,
  -- [{id, text, due, done, taskId}]; taskId when the user made it a Jizza task.
  action_items jsonb not null default '[]'::jsonb,
  project_id uuid references cato_project(id) on delete set null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint cato_meeting_times_check check (ends_at is null or ends_at >= starts_at)
);
create index cato_meeting_user_idx on cato_meeting (user_id, starts_at);
create unique index cato_meeting_one_event on cato_meeting (user_id, calendar_source, external_id)
  where external_id is not null;
