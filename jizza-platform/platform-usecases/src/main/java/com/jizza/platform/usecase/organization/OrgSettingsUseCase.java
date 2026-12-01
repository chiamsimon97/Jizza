package com.jizza.platform.usecase.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.enums.WorkspaceType;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.organization.OrgRecords;
import com.jizza.engine.api.organization.OrgRecords.GrantScope;
import com.jizza.engine.api.organization.OrgRecords.UnitKind;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workspace.Membership;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import java.time.DateTimeException;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Whether Blueprints is turned on for an account, and the account's settings (spec 2.9, 5.12).
 * Turning it on creates the settings, the root of the tree and Jizza's default ladder of levels.
 */
@Service
public class OrgSettingsUseCase {

  /** What the client needs to show or hide the Blueprints menus. */
  public record Status(boolean server, boolean organization) {}

  /** Jizza's default ladder (spec 2.4): rank, name, starting scope. */
  static final List<Object[]> DEFAULT_LEVELS = List.of(
      new Object[] {1, "Executive", GrantScope.ORG},
      new Object[] {2, "Head", GrantScope.SUBTREE},
      new Object[] {3, "Lead", GrantScope.SUBTREE},
      new Object[] {4, "Senior", GrantScope.UNIT},
      new Object[] {5, "Member", GrantScope.SEAT});

  private static final Pattern PREFIX = Pattern.compile("^[A-Z][A-Z0-9]{1,7}$");
  private static final Pattern CLOCK = Pattern.compile("^([01]\\d|2[0-3]):[0-5]\\d$");

  private final OrgGuard guard;
  private final OrgStore store;
  private final WorkspaceDirectory directory;

  private final OrgClockService clocks;
  private final org.springframework.beans.factory.ObjectProvider<AdhocUseCase> adhoc;

  public OrgSettingsUseCase(OrgGuard guard, OrgStore store, WorkspaceDirectory directory, OrgClockService clocks,
                            org.springframework.beans.factory.ObjectProvider<AdhocUseCase> adhoc) {
    this.adhoc = adhoc;
    this.guard = guard;
    this.store = store;
    this.directory = directory;
    this.clocks = clocks;
  }

  /** Never throws for a stranger: it only says whether this account has Blueprints on. */
  @Transactional(readOnly = true)
  public Status status(Access access) {
    boolean on = directory.membership(access.workspaceId(), access.userId())
        .filter(Membership::active).filter(m -> m.workspaceType().hasMembers())
        .isPresent() && store.settings(access.workspaceId()).isPresent();
    return new Status(true, on);
  }

  @Transactional(readOnly = true)
  public OrgRecords.Settings get(Access access) {
    var ctx = guard.enabled(access);
    return store.settings(ctx.workspaceId()).orElseThrow();
  }

  @Transactional
  public OrgRecords.Settings enable(Access access) {
    var ctx = guard.member(access);
    store.lock(ctx.workspaceId());
    var existing = store.settings(ctx.workspaceId());
    if (existing.isPresent()) return existing.get();
    boolean family = ctx.member().workspaceType() == WorkspaceType.FAMILY;
    ObjectNode calendar = Json.obj().put("tz", "Asia/Kolkata");
    calendar.putPOJO("days", family ? List.of(1, 2, 3, 4, 5, 6, 7) : List.of(1, 2, 3, 4, 5));
    calendar.put("start", family ? "07:00" : "09:30").put("end", family ? "22:00" : "18:30");
    var settings = store.enable(ctx.workspaceId(), calendar, family ? "FAM" : "JOB");
    for (Object[] level : DEFAULT_LEVELS) {
      store.insertLevel(ctx.workspaceId(), (Integer) level[0], (String) level[1], (GrantScope) level[2]);
    }
    var root = store.insertUnit(ctx.workspaceId(), null, family ? UnitKind.HOUSEHOLD : UnitKind.COMPANY,
        ctx.member().workspaceName(), 0, null);
    guard.changed(ctx, "blueprints_enabled", ctx.member().workspaceName(), null,
        Json.obj().put("rootUnitId", root.id().toString()));
    adhoc.getObject().ensure(ctx.workspaceId());
    return settings;
  }

  /** The editable parts of the settings; a field left out keeps its value. */
  public record Update(JsonNode calendar, Boolean membersAgentsMayRead, Boolean membersAgentsMayRemember,
                       JsonNode escalation, String jobPrefix) {}

  @Transactional
  public OrgRecords.Settings update(Access access, Update in) {
    var ctx = guard.enabled(access);
    var current = store.settings(ctx.workspaceId()).orElseThrow();
    JsonNode calendar = in.calendar() == null ? current.calendar() : checkCalendar(in.calendar());
    JsonNode escalation = in.escalation() == null ? current.escalation() : checkEscalation(in.escalation());
    String prefix = in.jobPrefix() == null ? current.jobPrefix() : in.jobPrefix().trim();
    if (!PREFIX.matcher(prefix).matches()) {
      throw new ValidationException("The job number prefix is 2 to 8 capital letters or digits, "
          + "starting with a letter (for example JOB).");
    }
    var saved = store.updateSettings(ctx.workspaceId(), calendar,
        in.membersAgentsMayRead() == null ? current.agentsMayRead() : in.membersAgentsMayRead(),
        in.membersAgentsMayRemember() == null ? current.agentsMayRemember() : in.membersAgentsMayRemember(),
        escalation, prefix);
    guard.changed(ctx, "settings_changed", "settings", current, saved);
    if (!calendar.equals(current.calendar()) || !escalation.equals(current.escalation())) clocks.recomputeAll(ctx.workspaceId());
    return saved;
  }

  // ── Holidays (spec 2.9): the owner's list, empty to start with ────────────

  @Transactional(readOnly = true)
  public List<OrgRecords.Holiday> holidays(Access access) {
    return store.holidays(guard.enabled(access).workspaceId());
  }

  @Transactional
  public OrgRecords.Holiday addHoliday(Access access, java.time.LocalDate day, String name) {
    var ctx = guard.enabled(access);
    if (day == null) throw new ValidationException("Give the date of the holiday.");
    String label = name == null ? "" : name.trim();
    if (label.length() > 100) throw new ValidationException("The name is limited to 100 characters.");
    var saved = store.saveHoliday(ctx.workspaceId(), day, label);
    guard.changed(ctx, "holiday_added", day.toString(), null, Json.obj().put("name", label));
    clocks.recomputeAll(ctx.workspaceId());
    return saved;
  }

  @Transactional
  public void removeHoliday(Access access, java.util.UUID id) {
    var ctx = guard.enabled(access);
    if (!store.deleteHoliday(ctx.workspaceId(), id)) throw new com.jizza.engine.api.error.NotFoundException("Holiday", id);
    guard.changed(ctx, "holiday_removed", id.toString(), null, null);
    clocks.recomputeAll(ctx.workspaceId());
  }

  static JsonNode checkCalendar(JsonNode c) {
    if (!c.isObject()) throw new ValidationException("The calendar is not valid.");
    try {
      ZoneId.of(c.path("tz").asText(""));
    } catch (DateTimeException e) {
      throw new ValidationException("Choose a time zone such as Asia/Kolkata.");
    }
    Set<Integer> seen = new HashSet<>();
    if (!c.path("days").isArray() || c.path("days").isEmpty()) {
      throw new ValidationException("Choose at least one working day.");
    }
    for (JsonNode d : c.path("days")) {
      if (!d.isInt() || d.asInt() < 1 || d.asInt() > 7 || !seen.add(d.asInt())) {
        throw new ValidationException("Working days are numbers from 1 (Monday) to 7 (Sunday).");
      }
    }
    String start = c.path("start").asText("");
    String end = c.path("end").asText("");
    if (!CLOCK.matcher(start).matches() || !CLOCK.matcher(end).matches()
        || !LocalTime.parse(start).isBefore(LocalTime.parse(end))) {
      throw new ValidationException("Working hours run from a start to a later end, like 09:30 to 18:30.");
    }
    return c;
  }

  static JsonNode checkEscalation(JsonNode e) {
    int queue = pct(e, "queueUnclaimedPct");
    int reminder = pct(e, "reminderPct");
    int pastDue = pct(e, "pastDuePct");
    int up = pct(e, "upPct");
    if (!(queue <= reminder && reminder < pastDue && pastDue < up)) {
      throw new ValidationException("Notice points must grow: queue, reminder, past due, then up.");
    }
    return e;
  }

  private static int pct(JsonNode e, String key) {
    JsonNode v = e.path(key);
    if (!v.isInt() || v.asInt() < 1 || v.asInt() > 1000) {
      throw new ValidationException(key + " is a whole number from 1 to 1000.");
    }
    return v.asInt();
  }
}
