-- JZ-30: an organization approves a module's pages as they are. A later publish waits for an
-- Owner or Admin again, and members keep seeing the version that was approved.
alter table module_page add column approved_version int;

-- Pages of modules already approved stay as their members see them today.
update module_page p set approved_version = p.published_version
  from module m
  where m.id = p.module_id and m.org_status = 'approved' and p.published is not null;
