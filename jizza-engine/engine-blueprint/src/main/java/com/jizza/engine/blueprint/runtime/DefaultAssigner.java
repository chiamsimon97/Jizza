package com.jizza.engine.blueprint.runtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.blueprint.Assigner;
import com.jizza.engine.api.blueprint.BlueprintCodec.StageSpec;
import com.jizza.engine.api.blueprint.Rule;
import com.jizza.engine.api.blueprint.Target;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Assignment (spec 2.8): who gets a stage when it is entered. A pure function of the snapshot; the
 * same input always gives the same person. Every rule skips vacant seats and holders who are away
 * with no stand-in; a vacant seat sends the work to the unit's head, then the next head up, then the
 * account Owner; nobody decides a gate on their own job.
 */
@Component
public class DefaultAssigner implements Assigner {

  @Override
  public Assignment assign(Snapshot s, Request r) {
    return new Run(s, r).assign();
  }

  @Override
  public List<Seat> claimants(Snapshot s, UUID unitId, boolean includeBelow, List<UUID> positionIds) {
    return claimantsOf(s, unitId, includeBelow, positionIds);
  }

  static List<Seat> claimantsOf(Snapshot s, UUID unitId, boolean includeBelow, List<UUID> positionIds) {
    Unit unit = s.units().get(unitId);
    return s.seats().values().stream()
        .filter(seat -> !seat.vacant())
        .filter(seat -> positionIds == null || positionIds.isEmpty() || positionIds.contains(seat.positionId()))
        .filter(seat -> inUnit(s, seat, unit, unitId, includeBelow))
        .sorted(ORDER).toList();
  }

  private static final Comparator<Seat> ORDER = Comparator.comparingInt(Seat::sort).thenComparing(Seat::title,
      String.CASE_INSENSITIVE_ORDER).thenComparing(Seat::id);

  private static boolean inUnit(Snapshot s, Seat seat, Unit unit, UUID unitId, boolean below) {
    if (seat.unitId().equals(unitId)) return true;
    if (!below || unit == null) return false;
    Unit own = s.units().get(seat.unitId());
    return own != null && own.path() != null && unit.path() != null && own.path().startsWith(unit.path());
  }

  private static final class Run {
    final Snapshot s;
    final Request r;
    final List<String> notes = new ArrayList<>();

    Run(Snapshot s, Request r) {
      this.s = s;
      this.r = r;
    }

    Assignment assign() {
      StageSpec spec = r.spec();
      Target target = spec.target();
      Rule rule = spec.rule() == null ? Rule.HEAD_OF_UNIT : spec.rule();
      Resolved at = resolve(target);
      Assignment result;
      if (at == null) {
        notes.add("target missing");
        result = fallbackFromAnywhere();
      } else {
        result = switch (rule) {
          case SEAT_HOLDER -> at.seat != null ? seatHolder(at.seat) : headOf(at.unitId, "head of unit");
          case HEAD_OF_UNIT -> headOf(at.unitIdOrSeatUnit(s), "head of unit");
          case TEAM_QUEUE -> queue(at, spec);
          case ROUND_ROBIN, LEAST_BUSY -> pick(at, rule);
        };
      }
      if (r.gate() && result.kind() == Kind.PERSON) result = selfApproval(result);
      return result;
    }

    // ── Targets ───────────────────────────────────────────────────────────

    record Resolved(Seat seat, UUID unitId, boolean includeBelow) {
      UUID unitIdOrSeatUnit(Snapshot s) {
        return unitId != null ? unitId : seat.unitId();
      }
    }

    Resolved resolve(Target t) {
      if (t == null) return null;
      return switch (t.kind()) {
        case SEAT -> seatOf(t.seatId());
        case UNIT -> unitOf(t.unitId(), t.includeBelow());
        case POSTER_MANAGER -> {
          Seat poster = r.posterSeatId() == null ? null : s.seats().get(r.posterSeatId());
          Seat manager = poster == null ? null : reportsTo(poster);
          if (manager == null) {
            notes.add("the poster has no manager seat");
            yield null;
          }
          yield new Resolved(manager, null, false);
        }
        case UNIT_IN_FIELD -> {
          String id = text(value(t.field()));
          yield unitOf(uuid(id), t.includeBelow());
        }
        case PERSON_IN_FIELD -> {
          Seat seat = seatOfPerson(value(t.field()));
          yield seat == null ? null : new Resolved(seat, null, false);
        }
        case MANAGER_OF_PERSON_IN_FIELD -> {
          Seat seat = seatOfPerson(value(t.field()));
          Seat manager = seat == null ? null : reportsTo(seat);
          yield manager == null ? null : new Resolved(manager, null, false);
        }
        case ROUTING_TABLE -> {
          String v = text(value(t.field()));
          Target.Row hit = t.defaultRow();
          for (Target.Row row : t.rows()) if (row.value() != null && row.value().equals(v)) hit = row;
          if (hit == null) yield null;
          yield hit.toUnit() ? unitOf(hit.unitId(), false) : seatOf(hit.seatId());
        }
      };
    }

    Resolved seatOf(UUID id) {
      Seat seat = id == null ? null : s.seats().get(id);
      return seat == null ? null : new Resolved(seat, null, false);
    }

    Resolved unitOf(UUID id, boolean below) {
      return id == null || !s.units().containsKey(id) ? null : new Resolved(null, id, below);
    }

    JsonNode value(String field) {
      if (field == null) return null;
      JsonNode v = r.record() == null ? null : r.record().get(field);
      if (v == null || v.isNull()) v = r.startValues() == null ? null : r.startValues().get(field);
      return v;
    }

    /** A person field holds {userId} or {name, email} for someone with no account; or the id as text. */
    Seat seatOfPerson(JsonNode person) {
      if (person == null || person.isNull()) return null;
      UUID user = uuid(person.isObject() ? person.path("userId").asText(null) : person.asText(null));
      String name = person.isObject() ? person.path("name").asText(null) : null;
      List<Seat> mine = s.seats().values().stream().sorted(ORDER).toList();
      for (Seat seat : mine) if (user != null && user.equals(seat.holderUserId())) return seat;
      for (Seat seat : mine) {
        if (seat.vacant() && name != null && name.equalsIgnoreCase(seat.plannedName())) return seat;
      }
      return null;
    }

    Seat reportsTo(Seat seat) {
      if (seat.reportsToSeatId() != null && s.seats().containsKey(seat.reportsToSeatId())) {
        return s.seats().get(seat.reportsToSeatId());
      }
      Unit unit = s.units().get(seat.unitId());
      while (unit != null) {
        Seat head = unit.headSeatId() == null ? null : s.seats().get(unit.headSeatId());
        if (head != null && !head.id().equals(seat.id())) return head;
        unit = unit.parentId() == null ? null : s.units().get(unit.parentId());
      }
      return null;
    }

    // ── Rules ─────────────────────────────────────────────────────────────

    boolean allowed(UUID user) {
      if (user == null) return false;
      if (r.excludedUserIds() != null && r.excludedUserIds().contains(user)) return false;
      return true;
    }

    /** The person who would do the seat's work: the holder, or the stand-in when the holder is away; null if neither. */
    Holder holder(Seat seat) {
      if (seat.vacant()) return null;
      UUID user = seat.holderUserId();
      Away away = s.away().get(user);
      if (away == null) return new Holder(user, s.names().getOrDefault(user, seat.holderName()), null);
      UUID standIn = away.standInUserId();
      if (standIn != null && !s.away().containsKey(standIn)) {
        return new Holder(standIn, s.names().getOrDefault(standIn, "Stand-in"), user);
      }
      return null;
    }

    record Holder(UUID user, String name, UUID actingFor) {}

    Assignment person(Seat seat, Holder h, String badge, String explanation) {
      String text = explanation;
      if (!notes.isEmpty()) text += " (" + String.join("; ", notes) + ")";
      String shownBadge = h.actingFor() != null ? "acting for " + s.names().getOrDefault(h.actingFor(), "the holder") : badge;
      return new Assignment(Kind.PERSON, seat.unitId(), seat.id(), h.user(), h.name(), h.actingFor(), false, List.of(),
          shownBadge, text);
    }

    Assignment seatHolder(Seat seat) {
      Holder h = holder(seat);
      if (h != null && allowed(h.user())) return person(seat, h, null, "Seat holder: " + seat.title());
      if (h != null) notes.add(name(h.user()) + " held a stage this one keeps away from");
      else notes.add(seat.vacant() ? "vacant seat" + (seat.plannedName() == null ? "" : " for " + seat.plannedName())
          : name(seat.holderUserId()) + " is away");
      Assignment head = headOf(seat.unitId(), seat.vacant() ? "vacant seat" : "away");
      return head;
    }

    /** The unit's head, or the next head up, or the account Owner. */
    Assignment headOf(UUID unitId, String badge) {
      Unit unit = unitId == null ? null : s.units().get(unitId);
      Set<UUID> seen = new HashSet<>();
      while (unit != null && seen.add(unit.id())) {
        Seat head = unit.headSeatId() == null ? null : s.seats().get(unit.headSeatId());
        if (head != null) {
          Holder h = holder(head);
          if (h != null && allowed(h.user())) {
            boolean first = seen.size() == 1;
            return person(head, h, first && !"head of unit".equals(badge) ? badge : first ? null : "head of " + unit.name(),
                first ? "Head of unit: " + unit.name() : "Head of " + unit.name() + " (nearest head above)");
          }
        }
        unit = unit.parentId() == null ? null : s.units().get(unit.parentId());
      }
      return owner("No head seat is filled above");
    }

    Assignment owner(String why) {
      UUID owner = s.ownerUserId();
      if (owner == null || !allowed(owner)) {
        return new Assignment(Kind.NONE, null, null, null, null, null, false, List.of(), null, why + "; no one left to take it");
      }
      return new Assignment(Kind.PERSON, null, null, owner, s.names().getOrDefault(owner, "Owner"), null, false,
          List.of(), "account Owner", why + "; the account Owner");
    }

    Assignment fallbackFromAnywhere() {
      return owner("Target missing");
    }

    Assignment queue(Resolved at, StageSpec spec) {
      UUID unit = at.unitIdOrSeatUnit(s);
      List<UUID> positions = spec.positionIds();
      List<Seat> eligible = claimantsOf(s, unit, at.includeBelow(), positions).stream()
          .filter(seat -> allowed(seat.holderUserId()))
          .filter(seat -> !(r.gate() && forbiddenForGate(seat.holderUserId()))).toList();
      Unit u = s.units().get(unit);
      if (eligible.isEmpty()) {
        notes.add("nobody in " + (u == null ? "the unit" : u.name()) + " can claim it");
        return headOf(unit, "head of unit");
      }
      return new Assignment(Kind.QUEUE, unit, null, null, null, null, at.includeBelow(), List.copyOf(positions), null,
          "Queue of " + (u == null ? "the unit" : u.name()) + (at.includeBelow() ? " and below" : "") + ": "
              + eligible.size() + (eligible.size() == 1 ? " person" : " people") + " may claim it");
    }

    Assignment pick(Resolved at, Rule rule) {
      UUID unit = at.unitIdOrSeatUnit(s);
      Unit u = s.units().get(unit);
      List<Seat> seats = s.seats().values().stream().filter(seat -> inUnit(s, seat, u, unit, at.includeBelow()))
          .sorted(ORDER).toList();
      List<Seat> candidates = new ArrayList<>();
      Map<UUID, Holder> holders = new java.util.HashMap<>();
      for (Seat seat : seats) {
        Holder h = holder(seat);
        if (h == null || !allowed(h.user())) continue;
        if (r.gate() && forbiddenForGate(h.user())) continue;
        candidates.add(seat);
        holders.put(seat.id(), h);
      }
      if (candidates.isEmpty()) {
        notes.add("nobody in " + (u == null ? "the unit" : u.name()) + " could take it");
        return headOf(unit, "head of unit");
      }
      Seat chosen;
      String why;
      if (rule == Rule.ROUND_ROBIN) {
        int after = -1;
        for (int i = 0; i < seats.size(); i++) if (seats.get(i).id().equals(s.lastRoundRobinSeat())) after = i;
        chosen = null;
        for (int step = 1; step <= seats.size() && chosen == null; step++) {
          Seat next = seats.get(((after + step) % seats.size() + seats.size()) % seats.size());
          if (candidates.contains(next)) chosen = next;
        }
        if (chosen == null) chosen = candidates.get(0);
        why = "Round robin: next after " + (after < 0 ? "nobody" : seats.get(after).title());
      } else {
        Comparator<Seat> busy = Comparator
            .comparingInt((Seat seat) -> s.openStages().getOrDefault(holders.get(seat.id()).user(), 0))
            .thenComparing(seat -> s.lastAssigned().getOrDefault(seat.id(), Instant.MIN))
            .thenComparing(ORDER);
        chosen = candidates.stream().min(busy).orElseThrow();
        why = "Least busy: " + candidates.stream().map(seat -> holders.get(seat.id()).name() + " "
            + s.openStages().getOrDefault(holders.get(seat.id()).user(), 0)).collect(Collectors.joining(", "));
      }
      return person(chosen, holders.get(chosen.id()), null, why);
    }

    // ── Nobody decides a gate on their own job ────────────────────────────

    boolean forbiddenForGate(UUID user) {
      return user != null && (user.equals(r.posterUserId())
          || (r.subjectUserIds() != null && r.subjectUserIds().contains(user)));
    }

    /** A gate decided by the poster (or the person it is about) moves up to whom that seat reports to. */
    Assignment selfApproval(Assignment a) {
      if (!forbiddenForGate(a.userId())) return a;
      String why = a.actingForUserId() != null && a.userId().equals(r.posterUserId())
          ? "moved: the stand-in is the poster" : "moved: the approver is the poster or the person it is about";
      Seat seat = a.seatId() == null ? null : s.seats().get(a.seatId());
      Set<UUID> seen = new HashSet<>();
      while (seat != null && seen.add(seat.id())) {
        Seat up = reportsTo(seat);
        if (up == null) break;
        Holder h = holder(up);
        if (h != null && allowed(h.user()) && !forbiddenForGate(h.user())) {
          return new Assignment(Kind.PERSON, up.unitId(), up.id(), h.user(), h.name(), h.actingFor(), false, List.of(),
              h.actingFor() != null ? "acting for " + s.names().getOrDefault(h.actingFor(), "the holder") : null,
              why + " (" + a.explanation() + ")");
        }
        seat = up;
      }
      UUID owner = s.ownerUserId();
      if (owner != null && allowed(owner) && !forbiddenForGate(owner)) {
        return new Assignment(Kind.PERSON, null, null, owner, s.names().getOrDefault(owner, "Owner"), null, false,
            List.of(), "account Owner", why + "; the account Owner");
      }
      return new Assignment(Kind.NONE, null, null, null, null, null, false, List.of(), null,
          why + "; no independent approver");
    }

    String name(UUID user) {
      return s.names().getOrDefault(user, "someone");
    }

    static String text(JsonNode n) {
      if (n == null || n.isNull()) return null;
      return n.isObject() ? n.path("value").asText(null) : n.asText(null);
    }

    static UUID uuid(String id) {
      if (id == null) return null;
      try {
        return UUID.fromString(id.toLowerCase(Locale.ROOT));
      } catch (IllegalArgumentException e) {
        return null;
      }
    }
  }
}
