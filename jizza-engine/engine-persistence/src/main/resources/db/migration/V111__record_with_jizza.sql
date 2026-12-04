-- Record with Jizza: a recording can carry a video of the tab and pictures taken before each step,
-- sent by the browser after the person has seen them. The AI suggests workflows from them once;
-- each suggestion is a normal draft in review, and saving it makes an ordinary recorded workflow.
-- The video parts and pictures stay in device_files (envelope-encrypted, see AgentGatewayService);
-- these rows only point at them. No step contents or typed values here.
alter table web_recordings add column source text;

create table web_recording_media (
  recording_id uuid primary key references web_recordings(id) on delete cascade,
  owner_id uuid not null references users(id) on delete cascade,
  status text not null,
  max_minutes int not null,
  duration_ms bigint,
  video_bytes bigint not null default 0,
  segments jsonb not null default '[]',
  frames jsonb not null default '[]',
  cut jsonb not null default '[]',
  hidden jsonb not null default '[]',
  reason text,
  analysis jsonb,
  model text,
  cost_units numeric(12, 6),
  error_kind text,
  created_at timestamptz not null default now(),
  received_at timestamptz,
  analysed_at timestamptz,
  expires_at timestamptz not null
);
create index web_recording_media_owner on web_recording_media(owner_id);
create index web_recording_media_expiry on web_recording_media(status, expires_at);

create table web_recording_suggestions (
  id uuid primary key,
  recording_id uuid not null references web_recordings(id) on delete cascade,
  owner_id uuid not null references users(id) on delete cascade,
  idx int not null,
  name text not null,
  draft_id uuid references web_recordings(id) on delete set null,
  -- The AI's proposal after Jizza's checks, sealed: kept so the approval can be compared with it.
  proposal bytea not null,
  status text not null,
  workflow_id uuid,
  created_at timestamptz not null default now(),
  decided_at timestamptz,
  unique (recording_id, idx)
);
create index web_recording_suggestions_draft on web_recording_suggestions(draft_id);
