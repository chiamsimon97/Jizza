-- JZ-03: a newly paired device cannot approve smart sign-in until a probation period passes or
-- its owner confirms it in Settings > Devices. confirmed_at records that confirmation. Devices
-- paired before this change are older than the probation period, so they need no backfill.
alter table devices add column confirmed_at timestamptz;
