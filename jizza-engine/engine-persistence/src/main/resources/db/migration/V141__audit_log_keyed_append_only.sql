-- JZ-46: the audit chain is keyed, and the table is append-only.
--
-- hash_key_id names the master key the entry's HMAC was keyed with. Entries written before this
-- migration keep a null here and still verify as plain SHA-256.
alter table audit_log add column if not exists hash_key_id text;

-- Refuse changing or removing audit entries. The one exception is an account being deleted: its
-- rows go with it through the users foreign key's ON DELETE CASCADE, which runs as a nested
-- trigger (pg_trigger_depth() > 1). A plain DELETE or UPDATE from the application, or from anyone
-- with the application's database login, is refused.
create or replace function audit_log_append_only() returns trigger
language plpgsql as $$
begin
  if tg_op = 'DELETE' and pg_trigger_depth() > 1 then
    return old;
  end if;
  raise exception 'audit_log is append-only: % is not allowed', tg_op
    using errcode = 'insufficient_privilege';
end;
$$;

drop trigger if exists audit_log_no_update on audit_log;
create trigger audit_log_no_update before update on audit_log
  for each row execute function audit_log_append_only();

drop trigger if exists audit_log_no_delete on audit_log;
create trigger audit_log_no_delete before delete on audit_log
  for each row execute function audit_log_append_only();

drop trigger if exists audit_log_no_truncate on audit_log;
create trigger audit_log_no_truncate before truncate on audit_log
  for each statement execute function audit_log_append_only();
