-- The reach ladder (Organization mode, phase 1): Jizza reaches an app by MCP first, then an API
-- connector, then an RPA agent. A row here is a person's pin for one app: the way they want tried
-- first, and whether the app's other ways are withheld from their agents. No row = the ladder order.
create table app_reach_pins (
  user_id uuid not null references users(id) on delete cascade,
  app_key varchar(200) not null,
  method varchar(10) not null,
  only_this boolean not null default false,
  updated_at timestamptz not null default now(),
  primary key (user_id, app_key),
  constraint app_reach_pins_method_check check (method in ('MCP', 'API', 'RPA'))
);
