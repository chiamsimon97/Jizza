-- The redesign calls units "teams". Ad-hoc blueprints made before it still say "unit" in their description.
update org_blueprint
   set description = 'Pick the team that should do it. They do it, or pass it on to someone else.'
 where kind = 'adhoc'
   and description = 'Pick the unit that should do it. They do it, or pass it on to someone else.';
