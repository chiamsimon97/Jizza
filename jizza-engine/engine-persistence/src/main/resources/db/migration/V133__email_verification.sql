-- JZ-14: an email address is proven before it is trusted for invitations or the super admin role.
-- Accounts that already exist are treated as verified, so nothing changes for them.
alter table users add column email_verified_at timestamptz;
update users set email_verified_at = created_at;

create table email_verification_tokens (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references users(id) on delete cascade,
  token_hash varchar not null unique,
  expires_at timestamptz not null,
  used boolean not null default false,
  created_at timestamptz not null default now()
);
create index email_verification_tokens_user on email_verification_tokens (user_id);
