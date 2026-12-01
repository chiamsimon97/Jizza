package com.jizza.platform.usecase.organization;

import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.organization.OrgRecords.GrantScope;
import com.jizza.engine.api.organization.OrgRecords.Position;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.engine.api.organization.OrgRecords.Unit;
import com.jizza.engine.api.organization.OrgRecords.UnitKind;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.HashMap;

/**
 * Acme Soft, the fictional organization of spec section 10, as an in-memory snapshot: 11 units and
 * the seats that exist on 2026-11-23. Names are the people's, titles the positions'.
 */
final class AcmeSoft {

  final UUID workspace = UUID.randomUUID();
  final Map<String, Unit> units = new LinkedHashMap<>();
  final Map<String, Seat> seats = new LinkedHashMap<>();
  /** Positions by title, with the grants and scopes of spec Appendix A.2. */
  final Map<String, Position> positions = new LinkedHashMap<>();
  /** Each person by name: their user id, and their account role (everyone else is a user). */
  final Map<String, UUID> people = new LinkedHashMap<>();
  final Map<UUID, WorkspaceRole> roles = new HashMap<>();

  private static final String EIGHT = "org_tree_view,blueprint_view,blueprint_design,blueprint_publish,job_post,"
      + "job_view_scope,job_manage_scope,org_insights_view";
  private static final String FOUR = "org_tree_view,blueprint_view,job_post,job_view_scope";

  AcmeSoft() {
    position("CEO", GrantScope.ORG, EIGHT);
    for (String head : new String[] {"Delivery Manager", "PM Head", "Engineering Head"}) {
      position(head, GrantScope.SUBTREE, EIGHT);
    }
    for (String lead : new String[] {"BA Lead", "UI Lead", "Team Head", "QA Lead"}) {
      position(lead, GrantScope.SUBTREE, EIGHT);
    }
    position("HR Head", GrantScope.SUBTREE, "org_tree_view,blueprint_view,job_post,org_seats_manage@org");
    position("System Admin", GrantScope.UNIT, "org_tree_view,blueprint_view,job_post");
    position("Senior Software Engineer", GrantScope.UNIT, FOUR);
    position("Product Manager", GrantScope.UNIT, FOUR);
    for (String member : new String[] {"Business Analyst", "UI Designer", "Software Engineer", "QA Engineer"}) {
      position(member, GrantScope.SEAT, FOUR);
    }
    roles.put(person("Anita Rao"), WorkspaceRole.OWNER);
    for (String admin : new String[] {"Lakshmi Pillai", "Joseph Thomas", "Nikhil Verma"}) {
      roles.put(person(admin), WorkspaceRole.ADMIN);
    }

    unit("Acme Soft", UnitKind.COMPANY, null);
    unit("Delivery", UnitKind.DEPARTMENT, "Acme Soft");
    unit("Product management", UnitKind.DEPARTMENT, "Acme Soft");
    unit("Business analysis", UnitKind.TEAM, "Acme Soft");
    unit("UI team", UnitKind.TEAM, "Acme Soft");
    unit("Engineering", UnitKind.DEPARTMENT, "Acme Soft");
    unit("Backend squad", UnitKind.SQUAD, "Engineering");
    unit("Frontend squad", UnitKind.SQUAD, "Engineering");
    unit("QA team", UnitKind.TEAM, "Engineering");
    unit("HR", UnitKind.FUNCTION, "Acme Soft");
    unit("IT and systems", UnitKind.FUNCTION, "Acme Soft");

    head("Acme Soft", "CEO", "Anita Rao");
    head("Delivery", "Delivery Manager", "Sanjay Iyer");
    head("Product management", "PM Head", "Priya Nair");
    seat("Product management", "Product Manager", "Karan Mehta");
    head("Business analysis", "BA Lead", "Farah Khan");
    seat("Business analysis", "Business Analyst", "Rohit Bansal");
    head("UI team", "UI Lead", "Arjun Das");
    seat("UI team", "UI Designer", "Isha Sen");
    head("Engineering", "Engineering Head", "Vikram Shah");
    head("Backend squad", "Team Head", "Ravi Kumar");
    seat("Backend squad", "Senior Software Engineer", "Meera Joshi");
    seat("Backend squad", "Software Engineer", "Aditya Kulkarni");
    head("Frontend squad", "Team Head", "Neha Gupta");
    seat("Frontend squad", "Software Engineer", "Rahul Singh");
    head("QA team", "QA Lead", "Divya Menon");
    seat("QA team", "QA Engineer", null);
    head("HR", "HR Head", "Lakshmi Pillai");
    head("IT and systems", "System Admin", "Joseph Thomas");
    for (String name : people.keySet()) roles.putIfAbsent(people.get(name), WorkspaceRole.USER);
  }

  UUID user(String name) {
    return people.get(name);
  }

  private UUID person(String name) {
    return people.computeIfAbsent(name, n -> UUID.randomUUID());
  }

  /** "permission" grants at the position's scope; "permission@scope" names its own. */
  private void position(String title, GrantScope scope, String grants) {
    var array = com.jizza.engine.api.util.Json.mapper().createArrayNode();
    for (String g : grants.split(",")) {
      String[] parts = g.split("@");
      var node = array.addObject().put("permission", parts[0]);
      if (parts.length > 1) node.put("scope", parts[1]);
    }
    positions.put(title, new Position(UUID.randomUUID(), workspace, title, UUID.randomUUID(), scope, array,
        "active", null, 0));
  }

  /** The people with a seat or an account in the snapshot, ready for the access rules. */
  OrgSnapshot snapshot() {
    return OrgSnapshot.of(roles, units.values(), seats.values(), positions.values());
  }

  Unit u(String name) {
    return units.get(name);
  }

  Seat s(String unit, String title) {
    return seats.get(unit + "/" + title);
  }

  /** The units as the store would return them for the account. */
  List<Unit> allUnits() {
    return new ArrayList<>(units.values());
  }

  private void unit(String name, UnitKind kind, String parent) {
    UUID id = UUID.randomUUID();
    String path = OrgTreeRules.pathOf(parent == null ? null : units.get(parent).path(), id);
    units.put(name, new Unit(id, workspace, parent == null ? null : units.get(parent).id(), kind, name,
        null, units.size(), path, "active", null, 0));
  }

  private Seat seat(String unit, String title, String holder) {
    Seat seat = new Seat(UUID.randomUUID(), workspace, units.get(unit).id(), positions.get(title).id(), title,
        null, holder == null ? null : person(holder), holder, holder == null ? "Kavya" : null,
        holder == null ? "kavya@acme.test" : null, seats.size(), "active", holder == null, 0);
    seats.put(unit + "/" + title, seat);
    return seat;
  }

  private void head(String unit, String title, String holder) {
    Seat seat = seat(unit, title, holder);
    Unit u = units.get(unit);
    units.put(unit, new Unit(u.id(), u.workspaceId(), u.parentId(), u.kind(), u.name(), seat.id(),
        u.sort(), u.path(), u.status(), u.templateOrigin(), u.version()));
  }
}
