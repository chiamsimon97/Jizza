-- When a medicine schedule was added, as the application's clock saw it. Dose expansion starts
-- from this time, so a medicine added in the afternoon has no missed morning dose. created_at is
-- the database's own clock and stays as it was; older rows fall back to it.
alter table vita_medicine_schedule add column added_at timestamptz;
