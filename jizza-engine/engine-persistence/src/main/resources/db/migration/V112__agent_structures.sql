-- Agent Structures (Cato spec, Part A): facts said in chat that fit an agent's record (Kai's
-- Money, Vita's Health, Cato's Work) are written into that record instead of loose memory.
--
-- structure_write logs every such write, so the chat's Undo can reverse it and the audit can say
-- which message it came from. A write the user is asked to confirm first (a form card) is not a
-- write and has no row here. 'before' holds the row's values before an update; null when the write
-- created the row, so Undo deletes it.

create table structure_write (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  agent_key varchar(40) not null,
  slot_id varchar(80) not null,
  record_ref varchar(120) not null,
  status varchar(12) not null,
  token varchar(40) not null unique,
  source_message_id uuid,
  memory_id uuid references memories(id) on delete set null,
  slot_values jsonb not null default '{}'::jsonb,
  before jsonb,
  summary varchar(300),
  created_at timestamptz not null default now(),
  undone_at timestamptz,
  constraint structure_write_status_check check (status in ('saved', 'updated'))
);
create index structure_write_user_idx on structure_write (user_id, created_at desc);
create index structure_write_message_idx on structure_write (source_message_id);
