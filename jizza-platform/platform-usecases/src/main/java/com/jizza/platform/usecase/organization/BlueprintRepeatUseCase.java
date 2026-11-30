package com.jizza.platform.usecase.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.blueprint.WorkCalendar;
import com.jizza.engine.api.blueprint.WorkingClock;
import com.jizza.engine.api.error.ConflictException;
import com.jizza.engine.api.error.JizzaException;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.PermissionDeniedException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.organization.OrgRecords.Seat;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.organization.TemplateCatalog;
import com.jizza.engine.api.organization.TemplateCatalog.Store.Repeat;
import com.jizza.engine.api.util.Json;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Repeating jobs (spec 2.6): a saved start of a blueprint that posts itself daily, weekly or monthly, from
 * the seat of the person who set it up, on the account's working days. Posting is plain code: it posts as
 * that seat's holder through the same path as a person posting, so every rule of the blueprint still holds.
 * A repeat that cannot post (the seat is vacant, or the holder may no longer start the blueprint) is
 * skipped and noted in the organization's log; it is never posted as someone else.
 */
@Service
public class BlueprintRepeatUseCase {

  private static final Logger log = LoggerFactory.getLogger(BlueprintRepeatUseCase.class);

  private static final int PER_BLUEPRINT = 20;
  private static final int BATCH = 200;
  private static final int TITLE_MAX = 200;
  private static final List<String> EVERY = List.of("daily", "weekly", "monthly");

  public record RepeatIn(String title, JsonNode startValues, UUID fromSeatId, JsonNode schedule, Boolean on) {}

  public record RepeatView(UUID id, UUID blueprintId, String title, JsonNode startValues, UUID fromSeatId,
                           String fromSeatTitle, String fromHolder, JsonNode schedule, Instant nextAt, boolean on,
                           Instant lastPostedAt, String templateOrigin, Instant createdAt) {}

  private final OrgGuard guard;
  private final OrgStore org;
  private final BlueprintUseCase blueprints;
  private final JobUseCase jobs;
  private final OrgClockService clocks;
  private final TemplateCatalog.Store store;
  private final TransactionTemplate tx;

  public BlueprintRepeatUseCase(OrgGuard guard, OrgStore org, BlueprintUseCase blueprints, JobUseCase jobs,
                                OrgClockService clocks, TemplateCatalog.Store store, PlatformTransactionManager tm) {
    this.guard = guard;
    this.org = org;
    this.blueprints = blueprints;
    this.jobs = jobs;
    this.clocks = clocks;
    this.store = store;
    this.tx = new TransactionTemplate(tm);
  }

  // ── Reading and writing ───────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public List<RepeatView> list(Access who, UUID blueprintId) {
    var standing = blueprints.standing(who, blueprintId);
    UUID ws = standing.ctx().workspaceId();
    return store.repeats(ws, blueprintId).stream()
        .filter(r -> standing.canEdit() || standing.ctx().userId().equals(r.createdByUserId()))
        .map(r -> view(ws, r)).toList();
  }

  @Transactional
  public RepeatView create(Access who, UUID blueprintId, RepeatIn in) {
    var standing = blueprints.standing(who, blueprintId);
    var ctx = standing.ctx();
    UUID ws = ctx.workspaceId();
    org.lock(ws);
    if (standing.blueprint().archived() || standing.blueprint().currentVersion() == null) {
      throw new ConflictException("Only a published blueprint can repeat.");
    }
    if (store.repeats(ws, blueprintId).size() >= PER_BLUEPRINT) {
      throw new ConflictException("A blueprint can have up to " + PER_BLUEPRINT + " repeats.");
    }
    String title = title(in.title());
    Seat seat = mySeat(ctx, standing.canStart(), in.fromSeatId());
    JsonNode schedule = schedule(in.schedule());
    boolean on = in.on() == null || in.on();
    Instant next = on ? computeNext(schedule, clocks.now(), clocks.calendar(ws)) : null;
    Repeat made = store.insertRepeat(ws, blueprintId, title, values(in.startValues()), seat.id(), schedule, next, on, null, ctx.userId());
    guard.changed(ctx, "repeat_created", standing.blueprint().name() + ": " + title, null, Json.obj().put("repeatId", made.id().toString()));
    return view(ws, made);
  }

  @Transactional
  public RepeatView update(Access who, UUID blueprintId, UUID id, RepeatIn in) {
    var standing = blueprints.standing(who, blueprintId);
    var ctx = standing.ctx();
    UUID ws = ctx.workspaceId();
    org.lock(ws);
    Repeat r = own(standing, id);
    String title = in.title() == null ? r.title() : title(in.title());
    JsonNode startValues = in.startValues() == null ? r.startValues() : values(in.startValues());
    UUID seatId = r.fromSeatId();
    if (in.fromSeatId() != null && !in.fromSeatId().equals(r.fromSeatId())) {
      seatId = mySeat(ctx, standing.canStart(), in.fromSeatId()).id();
    }
    JsonNode schedule = in.schedule() == null ? r.schedule() : schedule(in.schedule());
    boolean on = in.on() == null ? r.on() : in.on();
    if (on && (!r.on() || in.schedule() != null)) mySeat(ctx, standing.canStart(), seatId);
    Instant next = !on ? null : (r.nextAt() != null && in.schedule() == null && r.on()) ? r.nextAt()
        : computeNext(schedule, clocks.now(), clocks.calendar(ws));
    Repeat saved = store.updateRepeat(ws, id, title, startValues, seatId, schedule, next, on);
    guard.changed(ctx, "repeat_changed", standing.blueprint().name() + ": " + title, null, Json.obj().put("on", on));
    return view(ws, saved);
  }

  @Transactional
  public void delete(Access who, UUID blueprintId, UUID id) {
    var standing = blueprints.standing(who, blueprintId);
    var ctx = standing.ctx();
    UUID ws = ctx.workspaceId();
    org.lock(ws);
    Repeat r = own(standing, id);
    store.deleteRepeat(ws, id);
    guard.changed(ctx, "repeat_deleted", standing.blueprint().name() + ": " + r.title(), null, null);
  }

  /** A repeat of this blueprint that the caller may change: its creator, or someone who may edit the blueprint. */
  private Repeat own(BlueprintUseCase.Standing standing, UUID id) {
    Repeat r = store.repeat(standing.ctx().workspaceId(), id).filter(x -> x.blueprintId().equals(standing.blueprint().id()))
        .orElseThrow(() -> new NotFoundException("Repeat", id));
    if (!standing.canEdit() && !standing.ctx().userId().equals(r.createdByUserId())) {
      throw new PermissionDeniedException(Permissions.BLUEPRINT_DESIGN, "org");
    }
    return r;
  }

  private Seat mySeat(OrgGuard.Ctx ctx, boolean canStart, UUID seatId) {
    if (seatId == null) throw new ValidationException("Choose the seat this repeat posts from.");
    Seat seat = org.seat(ctx.workspaceId(), seatId).filter(Seat::active).orElse(null);
    if (seat == null || !ctx.userId().equals(seat.holderUserId())) throw new ValidationException("You do not hold that seat.");
    if (!canStart) throw new PermissionDeniedException(Permissions.JOB_POST, "org");
    return seat;
  }

  private static String title(String raw) {
    String t = raw == null ? "" : raw.trim();
    if (t.isEmpty() || t.length() > TITLE_MAX) throw new ValidationException("Give the repeat a title of up to " + TITLE_MAX + " characters.");
    return t;
  }

  private static JsonNode values(JsonNode v) {
    if (v == null || v.isNull()) return Json.obj();
    if (!v.isObject()) throw new ValidationException("The start values must be an object.");
    if (v.toString().length() > 20_000) throw new ValidationException("The start values are too long.");
    return v;
  }

  /** {@code {every: daily|weekly|monthly, day}}: weekly takes 1 (Monday) to 7, monthly 1 to 31. */
  static JsonNode schedule(JsonNode s) {
    if (s == null || !s.isObject()) throw new ValidationException("Say how often this repeats.");
    String every = s.path("every").asText("");
    if (!EVERY.contains(every)) throw new ValidationException("A repeat is daily, weekly or monthly.");
    ObjectNode out = Json.obj().put("every", every);
    if (every.equals("daily")) return out;
    int max = every.equals("weekly") ? 7 : 31;
    int day = s.path("day").asInt(0);
    if (!s.path("day").canConvertToInt() || day < 1 || day > max) {
      throw new ValidationException(every.equals("weekly") ? "Choose a weekday, 1 (Monday) to 7 (Sunday)." : "Choose a day of the month, 1 to 31.");
    }
    return out.put("day", day);
  }

  private RepeatView view(UUID ws, Repeat r) {
    Seat seat = org.seat(ws, r.fromSeatId()).orElse(null);
    return new RepeatView(r.id(), r.blueprintId(), r.title(), r.startValues(), r.fromSeatId(),
        seat == null ? null : seat.title(), seat == null ? null : seat.holderName(), r.schedule(), r.nextAt(), r.on(),
        r.lastPostedAt(), r.templateOrigin(), r.createdAt());
  }

  // ── The clock ─────────────────────────────────────────────────────────────

  /** The first working moment strictly after {@code after} on a day the schedule names. */
  static Instant computeNext(JsonNode schedule, Instant after, WorkCalendar cal) {
    String every = schedule.path("every").asText("daily");
    int day = schedule.path("day").asInt(1);
    LocalDate date = after.atZone(cal.zone()).toLocalDate();
    for (int i = 0; i < 800; i++, date = date.plusDays(1)) {
      boolean match = switch (every) {
        case "weekly" -> date.getDayOfWeek() == DayOfWeek.of(day);
        case "monthly" -> date.getDayOfMonth() == Math.min(day, date.lengthOfMonth());
        default -> true;
      };
      if (!match) continue;
      Instant moment = WorkingClock.nextWorkingMoment(date.atStartOfDay(cal.zone()).toInstant(), cal);
      if (moment.isAfter(after)) return moment;
    }
    return null;
  }

  /** Posts every repeat that is due; run by the clock job. Returns how many jobs were posted. */
  public int tick(Instant now, UUID onlyWorkspace) {
    int posted = 0;
    for (Repeat r : store.dueRepeats(onlyWorkspace, now, BATCH)) {
      try {
        if (Boolean.TRUE.equals(tx.execute(s -> post(r, now)))) posted++;
      } catch (RuntimeException e) {
        log.warn("Could not post repeat {}", r.id(), e);
        try {
          String why = e instanceof JizzaException ? e.getMessage() : "the job could not be posted";
          tx.executeWithoutResult(s -> skip(r, now, "the person in the seat could not post it: " + why));
        } catch (RuntimeException again) {
          log.warn("Could not move repeat {} on", r.id(), again);
        }
      }
    }
    return posted;
  }

  private boolean post(Repeat r, Instant now) {
    UUID ws = r.workspaceId();
    Optional<Seat> seat = org.seat(ws, r.fromSeatId()).filter(Seat::active);
    if (seat.isEmpty() || seat.get().holderUserId() == null) {
      skip(r, now, "the seat it posts from is empty");
      return false;
    }
    WorkCalendar cal = clocks.calendar(ws);
    LocalDate today = now.atZone(cal.zone()).toLocalDate();
    var access = new Access(seat.get().holderUserId(), ws);
    var view = jobs.post(access, new JobUseCase.PostJob(r.blueprintId(), r.title(), "", "normal", null, false,
        resolve(r.startValues(), today), seat.get().id()));
    store.advanceRepeat(ws, r.id(), computeNext(r.schedule(), now, cal), now);
    org.log(ws, null, "Repeat", "repeat_posted", r.title(), null, Json.obj().put("job", view.number()));
    return true;
  }

  private void skip(Repeat r, Instant now, String why) {
    UUID ws = r.workspaceId();
    store.advanceRepeat(ws, r.id(), computeNext(r.schedule(), now, clocks.calendar(ws)), r.lastPostedAt());
    org.log(ws, null, "Repeat", "repeat_skipped", r.title(), null, Json.obj().put("why", why));
  }

  /** A value like {@code {"daysAfterPosting": 9}} becomes that date, counted from the day of posting. */
  static JsonNode resolve(JsonNode values, LocalDate today) {
    ObjectNode out = Json.obj();
    values.fields().forEachRemaining(e -> {
      JsonNode v = e.getValue();
      if (v.isObject() && v.has("daysAfterPosting")) out.put(e.getKey(), today.plusDays(v.path("daysAfterPosting").asLong()).toString());
      else out.set(e.getKey(), v);
    });
    return out;
  }
}
