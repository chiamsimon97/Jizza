package com.jizza.platform.usecase.cato.imports;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.cato.records.CatoTable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * JSON Resume (https://jsonresume.org/schema) in and out (spec 6.3), so the record is portable.
 * Import reads basics, work, education, skills, certificates, projects, awards and languages;
 * volunteer work and references (other people's words) are left out and said so.
 */
public final class JsonResume {

  private JsonResume() {}

  public static LinkedInExport.Read read(byte[] bytes) {
    JsonNode root;
    try {
      root = Json.mapper().readTree(bytes);
    } catch (Exception e) {
      throw new ValidationException("That file isn't valid JSON.");
    }
    if (root == null || !root.isObject() || !(root.has("basics") || root.has("work") || root.has("skills"))) {
      throw new ValidationException("That isn't a JSON Resume file (it needs basics, work or skills).");
    }
    List<ImportRow> rows = new ArrayList<>();
    List<String> notes = new ArrayList<>();
    JsonNode b = root.path("basics");
    ObjectNode p = Json.obj();
    LinkedInExport.put(p, "headline", text(b, "label"));
    LinkedInExport.put(p, "summary", text(b, "summary"));
    JsonNode loc = b.path("location");
    String place = String.join(", ", nonBlank(text(loc, "city"), text(loc, "region"), text(loc, "countryCode")));
    LinkedInExport.put(p, "location", place);
    ArrayNode links = Json.mapper().createArrayNode();
    if (text(b, "url") != null) links.add(text(b, "url"));
    for (JsonNode pr : b.path("profiles")) if (text(pr, "url") != null && links.size() < 10) links.add(text(pr, "url"));
    if (!links.isEmpty()) p.set("links", links);
    ArrayNode langs = Json.mapper().createArrayNode();
    for (JsonNode l : root.path("languages")) if (text(l, "language") != null) langs.add(text(l, "language"));
    if (!langs.isEmpty()) p.set("languages", langs);
    if (!p.isEmpty()) rows.add(new ImportRow(CatoTable.PROFILE, p));

    for (JsonNode w : root.path("work")) {
      String employer = text(w, "name") != null ? text(w, "name") : text(w, "company");
      if (employer == null || text(w, "position") == null) continue;
      ObjectNode v = Json.obj().put("employer", employer).put("title", text(w, "position"));
      LinkedInExport.put(v, "location", text(w, "location"));
      LinkedInExport.put(v, "summary", text(w, "summary"));
      month(v, "startMonth", text(w, "startDate"));
      month(v, "endMonth", text(w, "endDate"));
      list(v, "bullets", w.path("highlights"), 30);
      rows.add(new ImportRow(CatoTable.POSITION, v));
    }
    for (JsonNode e : root.path("education")) {
      if (text(e, "institution") == null) continue;
      ObjectNode v = Json.obj().put("institute", text(e, "institution"));
      LinkedInExport.put(v, "degree", text(e, "studyType"));
      LinkedInExport.put(v, "field", text(e, "area"));
      LinkedInExport.put(v, "gradeText", text(e, "score"));
      LinkedInExport.year(v, "startYear", text(e, "startDate"));
      LinkedInExport.year(v, "endYear", text(e, "endDate"));
      rows.add(new ImportRow(CatoTable.EDUCATION, v));
    }
    for (JsonNode s : root.path("skills")) {
      if (text(s, "name") == null) continue;
      ObjectNode v = Json.obj().put("name", text(s, "name"));
      String level = level(text(s, "level"));
      if (level != null) v.put("level", level);
      rows.add(new ImportRow(CatoTable.SKILL, v));
      for (JsonNode k : s.path("keywords")) {
        if (!k.asText().isBlank()) rows.add(new ImportRow(CatoTable.SKILL, Json.obj().put("name", k.asText().strip())));
      }
    }
    for (JsonNode c : root.path("certificates")) {
      if (text(c, "name") == null) continue;
      ObjectNode v = Json.obj().put("name", text(c, "name"));
      LinkedInExport.put(v, "issuer", text(c, "issuer"));
      LinkedInExport.put(v, "url", text(c, "url"));
      LinkedInExport.day(v, "issuedOn", text(c, "date"));
      rows.add(new ImportRow(CatoTable.CERTIFICATION, v));
    }
    for (JsonNode pr : root.path("projects")) {
      if (text(pr, "name") == null) continue;
      ObjectNode v = Json.obj().put("name", text(pr, "name"));
      LinkedInExport.put(v, "description", text(pr, "description"));
      if (pr.path("roles").isArray() && !pr.path("roles").isEmpty()) v.put("role", pr.path("roles").get(0).asText());
      List<String> outcome = new ArrayList<>();
      pr.path("highlights").forEach(h -> outcome.add(h.asText()));
      if (!outcome.isEmpty()) v.put("outcome", String.join("; ", outcome));
      list(v, "skills", pr.path("keywords"), 40);
      if (text(pr, "url") != null) v.putArray("links").add(text(pr, "url"));
      month(v, "startMonth", text(pr, "startDate"));
      month(v, "endMonth", text(pr, "endDate"));
      rows.add(new ImportRow(CatoTable.PROJECT, v));
    }
    for (JsonNode a : root.path("awards")) {
      if (text(a, "title") == null) continue;
      ObjectNode v = Json.obj().put("title", text(a, "title"));
      LinkedInExport.put(v, "detail", text(a, "summary"));
      LinkedInExport.put(v, "fromWhom", text(a, "awarder"));
      LinkedInExport.day(v, "onDate", text(a, "date"));
      rows.add(new ImportRow(CatoTable.ACHIEVEMENT, v));
    }
    if (root.path("volunteer").size() > 0) notes.add("Volunteer work was left out; add it as a job if you want it in the record.");
    if (root.path("references").size() > 0) notes.add("References were left out: they are other people's words.");
    return new LinkedInExport.Read(rows, notes);
  }

  /** The record as a JSON Resume document. */
  public static ObjectNode write(Map<CatoTable, List<ObjectNode>> rec) {
    ObjectNode out = Json.obj().put("$schema", "https://raw.githubusercontent.com/jsonresume/resume-schema/v1.0.0/schema.json");
    ObjectNode basics = out.putObject("basics");
    ObjectNode profile = rec.getOrDefault(CatoTable.PROFILE, List.of()).stream().findFirst().orElse(Json.obj());
    copy(profile, "headline", basics, "label");
    copy(profile, "summary", basics, "summary");
    if (profile.hasNonNull("location")) basics.putObject("location").put("city", profile.get("location").asText());
    ArrayNode profiles = basics.putArray("profiles");
    for (JsonNode l : profile.path("links")) {
      String url = l.asText();
      String network = url.contains("linkedin.") ? "LinkedIn" : url.contains("github.") ? "GitHub" : "Website";
      profiles.addObject().put("network", network).put("url", url);
    }
    ArrayNode work = out.putArray("work");
    for (ObjectNode j : rec.getOrDefault(CatoTable.POSITION, List.of())) {
      ObjectNode w = work.addObject().put("name", j.path("employer").asText()).put("position", j.path("title").asText());
      copy(j, "location", w, "location");
      copy(j, "summary", w, "summary");
      if (j.hasNonNull("startMonth")) w.put("startDate", j.get("startMonth").asText().substring(0, 7));
      if (j.hasNonNull("endMonth")) w.put("endDate", j.get("endMonth").asText().substring(0, 7));
      w.set("highlights", j.path("bullets").isArray() ? j.get("bullets").deepCopy() : Json.mapper().createArrayNode());
    }
    ArrayNode edu = out.putArray("education");
    for (ObjectNode e : rec.getOrDefault(CatoTable.EDUCATION, List.of())) {
      ObjectNode n = edu.addObject().put("institution", e.path("institute").asText());
      copy(e, "field", n, "area");
      copy(e, "degree", n, "studyType");
      copy(e, "gradeText", n, "score");
      if (e.hasNonNull("startYear")) n.put("startDate", e.get("startYear").asText());
      if (e.hasNonNull("endYear")) n.put("endDate", e.get("endYear").asText());
    }
    ArrayNode skills = out.putArray("skills");
    for (ObjectNode s : rec.getOrDefault(CatoTable.SKILL, List.of())) {
      ObjectNode n = skills.addObject().put("name", s.path("name").asText());
      if (s.hasNonNull("level")) n.put("level", s.get("level").asText());
    }
    ArrayNode certs = out.putArray("certificates");
    for (ObjectNode c : rec.getOrDefault(CatoTable.CERTIFICATION, List.of())) {
      ObjectNode n = certs.addObject().put("name", c.path("name").asText());
      copy(c, "issuer", n, "issuer");
      copy(c, "issuedOn", n, "date");
      copy(c, "url", n, "url");
    }
    ArrayNode projects = out.putArray("projects");
    for (ObjectNode pr : rec.getOrDefault(CatoTable.PROJECT, List.of())) {
      ObjectNode n = projects.addObject().put("name", pr.path("name").asText());
      copy(pr, "description", n, "description");
      if (pr.hasNonNull("outcome")) n.putArray("highlights").add(pr.get("outcome").asText());
      if (pr.hasNonNull("role")) n.putArray("roles").add(pr.get("role").asText());
      if (pr.path("skills").isArray()) n.set("keywords", pr.get("skills").deepCopy());
      if (pr.hasNonNull("startMonth")) n.put("startDate", pr.get("startMonth").asText().substring(0, 7));
      if (pr.hasNonNull("endMonth")) n.put("endDate", pr.get("endMonth").asText().substring(0, 7));
      if (pr.path("links").size() > 0) n.put("url", pr.path("links").get(0).asText());
    }
    ArrayNode awards = out.putArray("awards");
    for (ObjectNode a : rec.getOrDefault(CatoTable.ACHIEVEMENT, List.of())) {
      ObjectNode n = awards.addObject().put("title", a.path("title").asText());
      copy(a, "onDate", n, "date");
      copy(a, "fromWhom", n, "awarder");
      copy(a, "detail", n, "summary");
    }
    ArrayNode langs = out.putArray("languages");
    for (JsonNode l : profile.path("languages")) langs.addObject().put("language", l.asText());
    out.putObject("meta").put("version", "v1.0.0").put("canonical", "https://jsonresume.org/schema");
    return out;
  }

  private static void copy(JsonNode from, String f, ObjectNode to, String as) {
    if (from.hasNonNull(f) && !from.get(f).asText().isBlank()) to.put(as, from.get(f).asText());
  }

  private static String level(String s) {
    if (s == null) return null;
    String l = s.toLowerCase(java.util.Locale.ROOT);
    if (l.contains("expert") || l.contains("master")) return "expert";
    if (l.contains("advanced") || l.contains("strong")) return "strong";
    if (l.contains("intermediate") || l.contains("working")) return "working";
    if (l.contains("beginner") || l.contains("learning") || l.contains("basic")) return "learning";
    return null;
  }

  private static void month(ObjectNode v, String f, String s) {
    if (s == null) return;
    if (s.matches("\\d{4}-\\d{2}(-\\d{2})?")) v.put(f, s.substring(0, 7));
    else if (s.matches("\\d{4}")) v.put(f, s + "-01");
  }

  private static void list(ObjectNode v, String f, JsonNode arr, int max) {
    if (!arr.isArray() || arr.isEmpty()) return;
    ArrayNode out = Json.mapper().createArrayNode();
    for (JsonNode n : arr) {
      String t = n.asText().strip();
      if (t.isEmpty() || out.size() >= max) continue;
      out.add(t.length() > 200 ? t.substring(0, 200) : t);
    }
    if (!out.isEmpty()) v.set(f, out);
  }

  private static List<String> nonBlank(String... parts) {
    List<String> out = new ArrayList<>();
    for (String p : parts) if (p != null && !p.isBlank()) out.add(p);
    return out;
  }

  static String text(JsonNode n, String f) {
    return n.hasNonNull(f) && n.get(f).isValueNode() && !n.get(f).asText().isBlank() ? n.get(f).asText().strip() : null;
  }
}
