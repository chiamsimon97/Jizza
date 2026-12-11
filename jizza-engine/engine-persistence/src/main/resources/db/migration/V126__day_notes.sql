-- G7: a short diary entry per day, written each night: what the person asked, what ran, what was
-- decided. Shown on the Memory page under Days; the person can edit or delete one.
create table day_notes (
  id          uuid primary key default gen_random_uuid(),
  user_id     uuid not null references users(id) on delete cascade,
  day         date not null,
  text        text not null,
  edited      boolean not null default false,
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now(),
  unique (user_id, day)
);
