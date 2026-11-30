package com.jizza.platform.usecase.organization;

import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.engine.api.organization.OrgRecords.Unit;
import com.jizza.engine.api.organization.OrgRecords.UnitKind;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Acme Soft, the fictional organization of spec section 10, as an in-memory snapshot: 11 units and
 * the seats that exist on 2026-11-23. Names are the people's, titles the positions'.
 */
final class AcmeSoft {

  final UUID workspace = UUID.randomUUID();
  final Map<String, Unit> units = new LinkedHashMap<>();
  final Map<String, Seat> seats = new LinkedHashMap<>();

  AcmeSoft() {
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
    Seat seat = new Seat(UUID.randomUUID(), workspace, units.get(unit).id(), UUID.randomUUID(), title,
        null, holder == null ? null : UUID.randomUUID(), holder, holder == null ? "Kavya" : null,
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
