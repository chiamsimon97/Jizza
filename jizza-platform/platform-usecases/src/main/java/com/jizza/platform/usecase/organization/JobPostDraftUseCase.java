package com.jizza.platform.usecase.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.blueprint.BlueprintCodec;
import com.jizza.engine.api.blueprint.BlueprintStore;
import com.jizza.engine.api.blueprint.BlueprintStore.Blueprint;
import com.jizza.engine.api.blueprint.BlueprintStore.Version;
import com.jizza.engine.api.blueprint.Field;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.engine.api.organization.OrgRecords.Unit;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.organization.OrgGrants.Effective;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Posting from chat (spec 2.12, 5.14): what a person's agent may offer on a confirm card. It lists the
 * blueprints the person may start and prepares a start form with what the person said, so they can
 * check it. It never posts: a job exists only after the person presses Post on the card, which goes
 * through {@link JobUseCase#post} as them. No model chooses a route or an assignee here.
 */
@Service
public class JobPostDraftUseCase {

  private static final Set<String> PRIORITIES = Set.of("low", "normal", "high", "urgent");
  private static final int UNITS_MAX = 60;

  public record FieldView(String key, String label, String type, boolean required, List<String> choices) {}

  public record Startable(UUID id, String name, String description, boolean allowConfidential, List<FieldView> startForm) {}

  public record SeatView(UUID id, String label) {}

  public record Offer(UUID organizationId, String organization, List<Startable> blueprints, List<UnitRef> units) {}

  public record UnitRef(UUID id, String name) {}

  /** The card: everything the person sees before anything is posted. */
  public record Draft(UUID organizationId, String organization, UUID blueprintId, String blueprint, String numberPrefix,
                      String title, String brief, String priority, LocalDate wantedBy, boolean allowConfidential,
                      List<FieldView> startForm, ObjectNode startValues, List<SeatView> seats, List<UnitRef> units,
                      List<String> leftOut) {}

  private final OrgGuard guard;
  private final OrgAccess access;
  private final OrgStore org;
  private final BlueprintStore blueprints;
  private final JobUseCase jobs;

  public JobPostDraftUseCase(OrgGuard guard, OrgAccess access, OrgStore org, BlueprintStore blueprints, JobUseCase jobs) {
    this.guard = guard;
    this.access = access;
    this.org = org;
    this.blueprints = blueprints;
    this.jobs = jobs;
  }

  /** The blueprints the person may start in the account, with their start forms. */
  @Transactional(readOnly = true)
  public Offer offer(Access who) {
    var ctx = guard.enabled(who);
    UUID ws = ctx.workspaceId();
    OrgSnapshot snapshot = access.snapshot(ws);
    Effective effective = access.effective(snapshot, ws, ctx.userId());
    List<Startable> out = new ArrayList<>();
    for (Blueprint bp : blueprints.blueprints(ws)) {
      if (!jobs.mayStart(ctx, snapshot, effective, bp)) continue;
      Version v = blueprints.version(ws, bp.id(), bp.currentVersion()).orElse(null);
      if (v == null) continue;
      out.add(new Startable(bp.id(), bp.name(), bp.description(), bp.allowConfidential(), fields(BlueprintCodec.fields(v.startForm()))));
    }
    return new Offer(ws, ctx.member().workspaceName(), out, units(snapshot));
  }

  /**
   * Prepares the card. A value the form cannot take is left out and named, as on Kai's forms; a missing
   * required field is not an error here, the person fills it in on the card.
   */
  @Transactional(readOnly = true)
  public Draft draft(Access who, UUID blueprintId, String title, String brief, String priority, String wantedBy, JsonNode values) {
    var ctx = guard.enabled(who);
    UUID ws = ctx.workspaceId();
    OrgSnapshot snapshot = access.snapshot(ws);
    Effective effective = access.effective(snapshot, ws, ctx.userId());
    Blueprint bp = blueprintId == null ? null : blueprints.blueprint(ws, blueprintId).orElse(null);
    if (bp == null || !jobs.mayStart(ctx, snapshot, effective, bp)) throw new NotFoundException("Blueprint", blueprintId);
    Version v = blueprints.version(ws, bp.id(), bp.currentVersion()).orElseThrow();
    List<Field> form = BlueprintCodec.fields(v.startForm());
    List<String> left = new ArrayList<>();
    ObjectNode kept = Json.obj();
    if (values != null && values.isObject()) {
      values.fields().forEachRemaining(e -> {
        Field f = form.stream().filter(x -> x.key().equals(e.getKey())).findFirst().orElse(null);
        if (f == null) {
          left.add(e.getKey() + ": not on this form");
          return;
        }
        try {
          ObjectNode one = FieldValues.validate(List.of(f), Json.obj().set(e.getKey(), e.getValue()), false);
          if (one.has(e.getKey())) kept.set(e.getKey(), one.get(e.getKey()));
        } catch (ValidationException bad) {
          left.add(e.getKey() + ": " + bad.getMessage());
        }
      });
    }
    String p = priority == null || priority.isBlank() ? "normal" : priority.trim().toLowerCase(Locale.ROOT);
    if (!PRIORITIES.contains(p)) {
      left.add("priority: " + priority);
      p = "normal";
    }
    LocalDate wanted = null;
    if (wantedBy != null && !wantedBy.isBlank()) {
      try {
        wanted = LocalDate.parse(wantedBy.trim());
      } catch (DateTimeParseException e) {
        left.add("wantedBy: not a date");
      }
    }
    List<SeatView> seats = new ArrayList<>();
    for (Seat s : snapshot.seatsHeldBy(ctx.userId())) {
      Unit u = snapshot.units().get(s.unitId());
      var pos = snapshot.positions().get(s.positionId());
      seats.add(new SeatView(s.id(), (pos == null ? "Seat" : pos.name()) + (u == null ? "" : " · " + u.name())));
    }
    return new Draft(ws, ctx.member().workspaceName(), bp.id(), bp.name(), bp.numberPrefix(), clip(title, 200), clip(brief, 10_000), p,
        wanted, bp.allowConfidential(), fields(form), kept, seats, units(snapshot), left);
  }

  private static List<UnitRef> units(OrgSnapshot snapshot) {
    List<UnitRef> units = new ArrayList<>();
    for (Unit u : snapshot.units().values()) {
      if (u.active() && units.size() < UNITS_MAX) units.add(new UnitRef(u.id(), u.name()));
    }
    return units;
  }

  private static List<FieldView> fields(List<Field> fields) {
    List<FieldView> out = new ArrayList<>();
    for (Field f : fields) out.add(new FieldView(f.key(), f.label(), f.type().json(), f.required(), f.choices()));
    return out;
  }

  private static String clip(String s, int max) {
    String t = s == null ? "" : s.trim();
    return t.length() > max ? t.substring(0, max) : t;
  }
}
