-- Cato Work record, Phase 5: an import waiting for review. A LinkedIn export, a CV file or a JSON
-- Resume is read into rows the user checks (keep or skip, edit) before anything enters the record.
-- The file itself is not kept; the rows are the user's own data and go with the account.

create table cato_import (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  kind varchar(20) not null,
  filename varchar(200),
  status varchar(12) not null default 'review',
  -- [{key, kind, label, values, keep, inRecord}]
  rows jsonb not null default '[]'::jsonb,
  -- What saving did: {saved, updated, same, skipped, problems: [...]}
  result jsonb,
  -- Lines the reader could not place, for the review screen.
  notes jsonb not null default '[]'::jsonb,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint cato_import_kind_check check (kind in ('linkedin', 'cv_file', 'json_resume')),
  constraint cato_import_status_check check (status in ('review', 'saved', 'discarded'))
);
create index cato_import_user_idx on cato_import (user_id, created_at desc);
