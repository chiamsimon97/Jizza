-- JZ-34: a health share waits until the member it is for accepts it. Until then it gives them
-- nothing. They may also decline it, which ends it.
alter table vita_share add column accepted_at timestamptz;

-- Shares made before this stay as they are: accepted when they were granted.
update vita_share set accepted_at = granted_at;

alter table vita_share drop constraint vita_share_reason_check;
alter table vita_share add constraint vita_share_reason_check check (ended_reason is null or ended_reason in
  ('revoked', 'left_family', 'removed', 'account_deleted', 'record_closed', 'replaced', 'declined'));

-- JZ-60: an order carries the key the screen made for it, so sending it twice (a retry after a
-- timeout, a double click) places it once.
alter table fin_order add column idempotency_key varchar(64);
create unique index fin_order_idempotency on fin_order (user_id, idempotency_key) where idempotency_key is not null;
