-- Organization Blueprints, Phase 1: positions carry their grants (spec 2.4, 2.5).
--
-- org_position.grants (V100) is a list of {"permission": "...", "scope": "org|subtree|unit|seat"};
-- the scope is optional and falls back to the position's own. Which permissions may be granted is a
-- rule of the application (the catalogue in security/permissions.json is code, not data), so the
-- database only guarantees the shape: a list of objects, each naming a permission.
alter table org_position add constraint org_position_grants_shape check (
  jsonb_typeof(grants) = 'array'
  and not jsonb_path_exists(grants, '$[*] ? (@.type() != "object" || !exists(@.permission))')
);
