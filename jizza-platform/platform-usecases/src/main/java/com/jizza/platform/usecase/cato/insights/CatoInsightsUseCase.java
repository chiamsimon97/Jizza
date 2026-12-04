package com.jizza.platform.usecase.cato.insights;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.cato.home.MonthRanges;
import com.jizza.platform.usecase.cato.records.CatoRecordsUseCase;
import com.jizza.platform.usecase.cato.records.CatoTable;
import com.jizza.platform.usecase.cato.structure.CatoWriter;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What Cato works out from the record (spec 5): the skills map, the gap to a goal and the appraisal
 * pack. Every number here is counted in code from the user's own rows; nothing is the model's.
 */
@Service
public class CatoInsightsUseCase {

  /** Skill levels, lowest first. */
  public static final List<String> LEVELS = List.of("learning", "working", "strong", "expert");

  private final CatoRecordsUseCase records;

  public CatoInsightsUseCase(CatoRecordsUseCase records) {
    this.records = records;
  }

  // ── Skills map (5.1) ──────────────────────────────────────────────────────────

  /** One skill's place on the map. */
  private static final class Entry {
    String name;
    ObjectNode row;
    final List<MonthRanges.Range> ranges = new ArrayList<>();
    final ArrayNode evidence = Json.mapper().createArrayNode();
    YearMonth lastUsed;
    boolean current;
  }

  /**
   * Each skill with its months of use (jobs and projects that list it, overlaps counted once), when
   * it was last used and where; skills on the list with nothing behind them say so.
   */
  @Transactional(readOnly = true)
  public ObjectNode skillsMap(UUID user) {
    YearMonth now = YearMonth.from(CatoWriter.today());
    Map<String, Entry> map = map(user, now);
    ArrayNode skills = Json.mapper().createArrayNode();
    map.values().stream()
        .sorted(Comparator.comparingInt((Entry e) -> -MonthRanges.months(e.ranges)).thenComparing(e -> e.name.toLowerCase()))
        .forEach(e -> {
          int months = MonthRanges.months(e.ranges);
          ObjectNode n = skills.addObject().put("name", e.name).put("months", months)
              .put("years", Math.round(months / 1.2) / 10.0);
          if (e.row != null) {
            n.put("skillId", e.row.path("id").asText());
            n.set("level", e.row.path("level"));
            n.put("top", e.row.path("top").asBoolean());
          } else {
            n.putNull("skillId");
          }
          if (e.lastUsed != null) n.put("lastUsed", e.current ? "now" : e.lastUsed.toString());
          else if (e.row != null && e.row.hasNonNull("lastUsedMonth")) n.put("lastUsed", e.row.get("lastUsedMonth").asText().substring(0, 7));
          n.set("evidence", e.evidence);
          n.put("noEvidence", e.evidence.isEmpty());
        });
    return Json.obj().set("skills", skills);
  }

  private Map<String, Entry> map(UUID user, YearMonth now) {
    Map<String, Entry> map = new LinkedHashMap<>();
    for (ObjectNode s : records.list(user, CatoTable.SKILL)) {
      Entry e = entry(map, s.path("name").asText());
      e.row = s;
      e.name = s.path("name").asText();
    }
    for (ObjectNode j : records.list(user, CatoTable.POSITION)) {
      evidence(map, j, "position", j.path("title").asText() + " at " + j.path("employer").asText(), now, true);
    }
    for (ObjectNode p : records.list(user, CatoTable.PROJECT)) {
      evidence(map, p, "project", p.path("name").asText(), now, true);
    }
    for (ObjectNode c : records.list(user, CatoTable.CERTIFICATION)) {
      evidence(map, c, "certification", c.path("name").asText(), now, false);
    }
    for (ObjectNode l : records.list(user, CatoTable.LEARNING)) {
      if ("done".equals(l.path("status").asText())) evidence(map, l, "learning", l.path("title").asText(), now, false);
    }
    return map;
  }

  private static Entry entry(Map<String, Entry> map, String name) {
    return map.computeIfAbsent(CatoRecordsUseCase.normalize(name), k -> {
      Entry e = new Entry();
      e.name = name.strip();
      return e;
    });
  }

  private static void evidence(Map<String, Entry> map, ObjectNode row, String kind, String label, YearMonth now, boolean timed) {
    for (JsonNode n : row.path("skills")) {
      String name = n.asText("").strip();
      if (name.isEmpty()) continue;
      Entry e = entry(map, name);
      e.evidence.addObject().put("kind", kind).put("id", row.path("id").asText()).put("label", label);
      if (!timed) continue;
      MonthRanges.Range r = MonthRanges.of(text(row, "startMonth"), text(row, "endMonth"), now);
      if (r == null) continue;
      e.ranges.add(r);
      boolean open = text(row, "endMonth") == null;
      if (open) e.current = true;
      if (e.lastUsed == null || r.to().isAfter(e.lastUsed)) e.lastUsed = r.to();
    }
  }

  // ── Gap to a goal (5.2) ───────────────────────────────────────────────────────

  /**
   * For each skill a goal needs: have (on the list at the level the goal needs or above), partial
   * (on the list lower, or used somewhere without a level) or missing; with learning items that
   * cover it. Learning to add is left to the user.
   */
  @Transactional(readOnly = true)
  public ObjectNode gap(UUID user, UUID goalId) {
    ObjectNode goal = records.get(user, CatoTable.GOAL, goalId);
    String need = goal.path("targetLevel").asText("strong");
    Map<String, Entry> map = map(user, YearMonth.from(CatoWriter.today()));
    List<ObjectNode> learning = records.list(user, CatoTable.LEARNING);
    ObjectNode out = Json.obj();
    out.set("goal", goal);
    ArrayNode rows = out.putArray("skills");
    int have = 0;
    for (JsonNode n : goal.path("skills")) {
      String name = n.asText("").strip();
      if (name.isEmpty()) continue;
      Entry e = map.get(CatoRecordsUseCase.normalize(name));
      String level = e != null && e.row != null && e.row.hasNonNull("level") ? e.row.get("level").asText() : null;
      int months = e == null ? 0 : MonthRanges.months(e.ranges);
      String state;
      if (level != null && LEVELS.indexOf(level) >= LEVELS.indexOf(need)) state = "have";
      else if (level != null || (e != null && (!e.evidence.isEmpty() || e.row != null))) state = "partial";
      else state = "missing";
      if ("have".equals(state)) have++;
      ObjectNode r = rows.addObject().put("name", name).put("state", state).put("months", months);
      if (level == null) r.putNull("level");
      else r.put("level", level);
      ArrayNode covers = r.putArray("learning");
      for (ObjectNode l : learning) {
        boolean linked = goalId.toString().equals(l.path("goalId").asText());
        boolean teaches = false;
        for (JsonNode s : l.path("skills")) {
          if (CatoRecordsUseCase.normalize(s.asText()).equals(CatoRecordsUseCase.normalize(name))) teaches = true;
        }
        if (teaches || (linked && l.path("skills").isEmpty())) {
          covers.addObject().put("id", l.path("id").asText()).put("title", l.path("title").asText())
              .put("status", l.path("status").asText());
        }
      }
    }
    out.put("needLevel", need);
    out.put("have", have);
    out.put("total", rows.size());
    return out;
  }

  // ── Appraisal pack (5.4) ──────────────────────────────────────────────────────

  /**
   * Everything from one period, for an appraisal: wins, projects that ran in it, certificates
   * earned, learning finished, feedback and appraisals, goals met; with the same as plain text.
   */
  @Transactional(readOnly = true)
  public ObjectNode appraisal(UUID user, String fromText, String toText) {
    LocalDate from = date(fromText, "from");
    LocalDate to = date(toText, "to");
    if (to.isBefore(from)) throw new ValidationException("The end of the period can't be before its start.");
    if (from.plusYears(5).isBefore(to)) throw new ValidationException("Pick a period of five years or less.");
    ObjectNode out = Json.obj().put("from", from.toString()).put("to", to.toString());
    ArrayNode wins = out.putArray("achievements");
    records.list(user, CatoTable.ACHIEVEMENT).stream().filter(a -> in(a, "onDate", from, to))
        .sorted(Comparator.comparing((ObjectNode a) -> a.path("onDate").asText())).forEach(wins::add);
    ArrayNode projects = out.putArray("projects");
    for (ObjectNode p : records.list(user, CatoTable.PROJECT)) {
      String start = text(p, "startMonth");
      String end = text(p, "endMonth");
      boolean startsBy = start == null || !LocalDate.parse(start).isAfter(to);
      boolean endsAfter = end == null || !YearMonth.parse(end.substring(0, 7)).atEndOfMonth().isBefore(from);
      if (start != null && startsBy && endsAfter) projects.add(p);
    }
    ArrayNode certs = out.putArray("certifications");
    records.list(user, CatoTable.CERTIFICATION).stream().filter(c -> in(c, "issuedOn", from, to)).forEach(certs::add);
    ArrayNode learning = out.putArray("learning");
    records.list(user, CatoTable.LEARNING).stream()
        .filter(l -> "done".equals(l.path("status").asText()) && in(l, "finishedOn", from, to)).forEach(learning::add);
    ArrayNode feedback = out.putArray("feedback");
    records.list(user, CatoTable.REVIEW).stream()
        .filter(r -> !"feedback_given".equals(r.path("kind").asText()) && in(r, "onDate", from, to))
        .sorted(Comparator.comparing((ObjectNode r) -> r.path("onDate").asText())).forEach(feedback::add);
    ArrayNode goals = out.putArray("goalsMet");
    records.list(user, CatoTable.GOAL).stream()
        .filter(g -> "met".equals(g.path("status").asText()) && in(g, "metOn", from, to)).forEach(goals::add);
    out.put("text", text(out));
    return out;
  }

  private static String text(ObjectNode pack) {
    StringBuilder sb = new StringBuilder("Work summary, " + pack.path("from").asText() + " to " + pack.path("to").asText() + "\n");
    section(sb, "Achievements", pack.path("achievements"), a -> a.path("onDate").asText() + ": " + a.path("title").asText()
        + (a.hasNonNull("metricText") ? " (" + a.get("metricText").asText() + ")" : "")
        + (a.hasNonNull("fromWhom") ? ", praised by " + a.get("fromWhom").asText() : ""));
    section(sb, "Projects", pack.path("projects"), p -> p.path("name").asText()
        + (p.hasNonNull("role") ? ", " + p.get("role").asText() : "")
        + (p.hasNonNull("outcome") ? ": " + p.get("outcome").asText() : ""));
    section(sb, "Certifications", pack.path("certifications"), c -> c.path("name").asText()
        + (c.hasNonNull("issuer") ? " (" + c.get("issuer").asText() + ")" : ""));
    section(sb, "Learning finished", pack.path("learning"), l -> l.path("title").asText()
        + (l.hasNonNull("provider") ? " (" + l.get("provider").asText() + ")" : ""));
    section(sb, "Feedback", pack.path("feedback"), r -> r.path("onDate").asText() + ": "
        + (r.hasNonNull("personName") ? r.get("personName").asText() + ": " : "")
        + String.join(" ", List.of(r.path("strengths").asText(""), r.path("notes").asText("")).stream().filter(s -> !s.isBlank()).toList()));
    section(sb, "Goals met", pack.path("goalsMet"), g -> g.path("title").asText() + " (" + g.path("metOn").asText() + ")");
    return sb.toString().strip();
  }

  private static void section(StringBuilder sb, String title, JsonNode rows, java.util.function.Function<JsonNode, String> line) {
    if (rows.isEmpty()) return;
    sb.append("\n").append(title).append("\n");
    rows.forEach(r -> sb.append("- ").append(line.apply(r).strip()).append("\n"));
  }

  private static boolean in(JsonNode row, String field, LocalDate from, LocalDate to) {
    String v = text(row, field);
    if (v == null) return false;
    LocalDate d = LocalDate.parse(v.substring(0, 10));
    return !d.isBefore(from) && !d.isAfter(to);
  }

  private static LocalDate date(String v, String name) {
    try {
      return LocalDate.parse(v);
    } catch (DateTimeParseException | NullPointerException e) {
      throw new ValidationException("Give " + name + " as a date (YYYY-MM-DD).");
    }
  }

  private static String text(JsonNode v, String f) {
    return v.hasNonNull(f) && !v.get(f).asText().isBlank() ? v.get(f).asText() : null;
  }
}
