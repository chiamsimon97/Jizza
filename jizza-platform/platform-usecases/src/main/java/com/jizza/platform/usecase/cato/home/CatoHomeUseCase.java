package com.jizza.platform.usecase.cato.home;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.cato.CatoRecords;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.cato.records.CatoRecordsUseCase;
import com.jizza.platform.usecase.cato.records.CatoTable;
import com.jizza.platform.usecase.cato.structure.CatoWriter;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The Work page's Home (spec 4.2.1): the current job, years of work, top skills, certificates
 * running out within 90 days, how full each list is, and the setup guide.
 */
@Service
public class CatoHomeUseCase {

  /** Setup guide steps, in order. */
  public static final List<String> STEPS = List.of("profile", "experience", "skills", "certifications");
  private static final Set<String> MARKS = Set.of("profile", "experience", "skills", "certifications", "hidden");
  public static final int EXPIRY_WINDOW_DAYS = 90;

  private final CatoRecordsUseCase records;
  private final CatoRecords store;

  public CatoHomeUseCase(CatoRecordsUseCase records, CatoRecords store) {
    this.records = records;
    this.store = store;
  }

  @Transactional(readOnly = true)
  public ObjectNode home(UUID user) {
    ObjectNode profile = records.profile(user);
    List<ObjectNode> jobs = records.list(user, CatoTable.POSITION);
    List<ObjectNode> skills = records.list(user, CatoTable.SKILL);
    List<ObjectNode> certs = records.list(user, CatoTable.CERTIFICATION);
    List<ObjectNode> education = records.list(user, CatoTable.EDUCATION);
    LocalDate today = CatoWriter.today();
    YearMonth now = YearMonth.from(today);

    ObjectNode out = Json.obj();
    out.set("profile", profile);
    ArrayNode current = out.putArray("currentJobs");
    jobs.stream().filter(j -> !j.hasNonNull("endMonth")).forEach(current::add);
    int months = MonthRanges.months(jobs.stream()
        .filter(j -> !"internship".equals(j.path("employmentType").asText()))
        .map(j -> MonthRanges.of(text(j, "startMonth"), text(j, "endMonth"), now)).toList());
    out.put("experienceMonths", months);
    ArrayNode top = out.putArray("topSkills");
    skills.stream().filter(s -> s.path("top").asBoolean()).limit(8).forEach(top::add);
    ArrayNode expiring = out.putArray("expiringCertifications");
    for (ObjectNode c : certs) {
      String exp = text(c, "expiresOn");
      if (exp == null || "lapsed".equals(c.path("status").asText())) continue;
      LocalDate d = LocalDate.parse(exp);
      if (!d.isAfter(today.plusDays(EXPIRY_WINDOW_DAYS))) {
        ObjectNode e = c.deepCopy();
        e.put("daysLeft", (int) java.time.temporal.ChronoUnit.DAYS.between(today, d));
        expiring.add(e);
      }
    }
    out.putObject("counts").put("positions", jobs.size()).put("education", education.size())
        .put("skills", skills.size()).put("certifications", certs.size());

    // Open applications by stage, and meetings today and tomorrow (spec 4.2 item 1).
    ObjectNode pipeline = out.putObject("openApplications");
    for (ObjectNode a : records.list(user, CatoTable.APPLICATION)) {
      String stage = a.path("stage").asText("applied");
      if (List.of("accepted", "rejected", "withdrawn").contains(stage)) continue;
      pipeline.put(stage, pipeline.path(stage).asInt(0) + 1);
    }
    ArrayNode meetings = out.putArray("nextMeetings");
    java.time.Instant from = java.time.Instant.now();
    java.time.Instant to = today.plusDays(2).atStartOfDay(CatoWriter.ZONE).toInstant();
    records.list(user, CatoTable.MEETING).stream()
        .filter(m -> {
          var at = java.time.OffsetDateTime.parse(m.path("startsAt").asText()).toInstant();
          return !at.isBefore(from.minus(java.time.Duration.ofHours(1))) && at.isBefore(to);
        })
        .sorted(java.util.Comparator.comparing((ObjectNode m) -> java.time.OffsetDateTime.parse(m.path("startsAt").asText()).toInstant()))
        .limit(5)
        .forEach(m -> meetings.addObject().put("id", m.path("id").asText()).put("title", m.path("title").asText())
            .put("startsAt", m.path("startsAt").asText()));

    JsonNode marks = profile.path("setupMarks");
    ObjectNode setup = out.putObject("setup");
    setup.put("hidden", marks.path("hidden").asBoolean(false));
    ArrayNode steps = setup.putArray("steps");
    Map<String, Boolean> done = Map.of(
        "profile", profile.hasNonNull("headline") || profile.hasNonNull("summary"),
        "experience", !jobs.isEmpty(),
        "skills", skills.stream().anyMatch(s -> s.path("top").asBoolean()),
        "certifications", !certs.isEmpty());
    for (String s : STEPS) {
      steps.addObject().put("key", s).put("done", done.get(s) || marks.path(s).asBoolean(false));
    }
    return out;
  }

  /** Marks setup steps done by hand, or hides the guide ({"hidden": true}). */
  @Transactional
  public ObjectNode setupMarks(UUID user, JsonNode body) {
    if (body == null || !body.isObject()) throw new ValidationException("Send the marks as an object.");
    ObjectNode profile = records.profile(user);
    ObjectNode marks = profile.path("setupMarks").isObject()
        ? ((ObjectNode) profile.get("setupMarks")).deepCopy() : Json.obj();
    body.fields().forEachRemaining(e -> {
      if (!MARKS.contains(e.getKey())) throw new ValidationException("Unknown step " + e.getKey() + ".");
      marks.put(e.getKey(), e.getValue().asBoolean(false));
    });
    ObjectNode values = Json.obj();
    values.put("setupMarks", marks.toString());
    if (profile.hasNonNull("id")) {
      store.update(CatoTable.PROFILE.table, user, UUID.fromString(profile.get("id").asText()), values);
    } else {
      store.insert(CatoTable.PROFILE.table, user, values);
    }
    return home(user);
  }

  private static String text(JsonNode v, String f) {
    return v.hasNonNull(f) ? v.get(f).asText() : null;
  }
}
