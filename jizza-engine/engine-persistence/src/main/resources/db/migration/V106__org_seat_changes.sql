-- Organization Blueprints, Phase 3 part 3 (spec 2.3, 5.7): stand-ins, seat hand-over and leavers.
-- A stage sent to a head because the seat it was meant for is vacant remembers that seat, so that
-- filling the seat moves the stage to the new holder. A leave may ask to move the unstarted stages when
-- it begins; "moved" records that this has been done once.
alter table org_stage_run add column intended_seat_id uuid references org_seat(id) on delete set null;
create index org_stage_run_intended_idx on org_stage_run (intended_seat_id)
  where intended_seat_id is not null and status in ('waiting', 'active');
create index org_stage_run_acting_idx on org_stage_run (acting_for_user_id)
  where acting_for_user_id is not null and status in ('waiting', 'active');

alter table org_member_profile add column away_move boolean not null default false;
alter table org_member_profile add column away_moved boolean not null default false;
