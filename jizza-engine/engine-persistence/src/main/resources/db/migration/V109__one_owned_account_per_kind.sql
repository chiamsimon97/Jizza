-- A person owns at most one Organization and at most one Family. Ownership itself lives on
-- workspace_members (role 'owner'), which does not know the account's type, so the rule is held
-- here: each Organization or Family names the owner it counts against, and that pair is unique.
--
-- The column is null for the Public organization, which the Super Admin holds by configuration and
-- which is not their own, and for the extra accounts of anyone who owned more than one before this
-- rule. Nothing is deleted: those people keep every account they own, can't create another, and
-- can hand the extras over with a transfer of ownership.
alter table workspaces add column ownership_claim_user_id uuid references users(id) on delete set null;

-- Each owner's oldest Organization and oldest Family carry the claim.
update workspaces w set ownership_claim_user_id = pick.user_id
  from (
    select distinct on (m.user_id, x.type) x.id, m.user_id
      from workspace_members m
      join workspaces x on x.id = m.workspace_id
     where m.role = 'owner' and x.type in ('organization', 'family') and not x.platform_public
     order by m.user_id, x.type, x.created_at, x.id
  ) pick
 where w.id = pick.id;

create unique index workspaces_one_owned_per_kind
  on workspaces (ownership_claim_user_id, type) where ownership_claim_user_id is not null;
