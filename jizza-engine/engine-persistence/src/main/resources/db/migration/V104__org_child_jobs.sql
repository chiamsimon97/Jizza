-- Organization Blueprints, Phase 3 part 1 (spec 2.7, 5.3, 5.8): child jobs opened by a stage that uses a
-- team blueprint. A child points at its parent job and at the parent stage run it completes; the parent
-- stage run finds its open child, and a parent finds its children, through these indexes.
create index org_job_parent_job_idx on org_job (parent_job_id) where parent_job_id is not null;
create index org_job_parent_run_idx on org_job (parent_stage_run_id) where parent_stage_run_id is not null;
