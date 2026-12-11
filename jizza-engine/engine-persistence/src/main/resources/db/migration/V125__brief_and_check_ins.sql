-- G33 and G26: the morning brief and check-ins, one row per person.
-- A note raised at low priority ("save for my brief") is kept quietly in the inbox, marked
-- proactive = 'held', and listed in the next brief; the brief marks it 'sent'. The context column
-- is sealed at rest, so the mark lives in a plain column of its own ('held', 'sent', 'digest' for
-- the brief itself, 'check-in' for a check-in's note).
create table proactive_settings (
  user_id                 uuid primary key references users(id) on delete cascade,
  brief_enabled           boolean not null default true,
  brief_at                time not null default '08:00',
  routine_to_brief        boolean not null default false,
  check_ins_enabled       boolean not null default false,
  check_in_every_minutes  int not null default 30 check (check_in_every_minutes between 15 and 720),
  check_in_from           time not null default '08:00',
  check_in_until          time not null default '20:00',
  check_in_monthly_limit  numeric(12,4) not null default 1.0 check (check_in_monthly_limit >= 0),
  time_zone               varchar(64),
  last_brief_on           date,
  last_check_in_at        timestamptz,
  limit_noted_for         date,
  updated_at              timestamptz not null default now()
);

alter table notifications add column proactive varchar(16)
  check (proactive in ('held', 'sent', 'digest', 'check-in'));

create index notifications_held_for_brief_idx on notifications (user_id)
  where proactive = 'held';
