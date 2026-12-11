-- Item ids a webhook trigger has already started workflows for (JZ-60). Claiming an id is one
-- insert under this primary key, so two deliveries of the same event at the same moment cannot
-- both start it. The older seen_ids list on service_triggers is still read, for ids seen before.
create table service_trigger_items (
  trigger_id uuid not null references service_triggers(id) on delete cascade,
  item_id varchar(512) not null,
  seen_at timestamptz not null default now(),
  primary key (trigger_id, item_id)
);
create index service_trigger_items_seen_at on service_trigger_items (seen_at);
