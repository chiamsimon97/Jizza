-- G36, G38, G39, G40: messaging channels. Each linked chat account is verified with a one-time
-- code the person sends from that account; messages from anyone else are ignored.
create table channel_links (
  id               uuid primary key default gen_random_uuid(),
  user_id          uuid not null references users(id) on delete cascade,
  kind             varchar(16) not null check (kind in ('telegram')),
  external_id      varchar(64),
  display_name     varchar(200),
  code_hash        varchar(64),
  code_expires_at  timestamptz,
  verified_at      timestamptz,
  choice           varchar(16) not null default 'questions'
                   check (choice in ('everything', 'questions', 'urgent', 'nothing')),
  created_at       timestamptz not null default now()
);
create unique index channel_links_external_idx on channel_links (kind, external_id)
  where external_id is not null;
create index channel_links_user_idx on channel_links (user_id);

-- Which chat a message sent to the channel belongs to, so a reply to it joins that chat (G39).
create table channel_messages (
  id                    uuid primary key default gen_random_uuid(),
  link_id               uuid not null references channel_links(id) on delete cascade,
  user_id               uuid not null references users(id) on delete cascade,
  direction             varchar(3) not null check (direction in ('in', 'out')),
  external_message_id   varchar(64),
  conversation_id       uuid references conversations(id) on delete set null,
  notification_id       uuid,
  created_at            timestamptz not null default now()
);
create index channel_messages_lookup_idx on channel_messages (link_id, external_message_id);

-- A message Jizza couldn't place: the person picks the chat with a button.
create table channel_route_asks (
  id            uuid primary key default gen_random_uuid(),
  link_id       uuid not null references channel_links(id) on delete cascade,
  user_id       uuid not null references users(id) on delete cascade,
  text          text not null,
  options       jsonb not null,
  answered_at   timestamptz,
  created_at    timestamptz not null default now()
);

create table channel_poll_state (
  kind          varchar(16) primary key,
  next_offset   bigint not null default 0
);

-- G40: Away mode. While it is on, routine notes wait for the brief and questions reach every
-- linked channel that isn't set to "nothing".
alter table proactive_settings add column away_from timestamptz;
alter table proactive_settings add column away_until timestamptz;
