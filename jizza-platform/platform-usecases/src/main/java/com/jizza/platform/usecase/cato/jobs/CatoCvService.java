package com.jizza.platform.usecase.cato.jobs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.cato.CatoRecords;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.cato.insights.CatoInsightsUseCase;
import com.jizza.platform.usecase.cato.records.CatoRecordsUseCase;
import com.jizza.platform.usecase.cato.records.CatoTable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Builds a CV version from the Work record only (spec 5.3): every line in it is a row's own text,
 * ordered by how much it shares with the job description when one is given. Next to it, the
 * description's requirement lines are listed as backed (with the rows' terms that back them) or not
 * backed by the record. Nothing is invented, and the user edits the result.
 */
@Service
public class CatoCvService {

  /** How many projects and wins a CV carries. */
  static final int MAX_PROJECTS = 4;
  static final int MAX_WINS = 5;
  static final int MAX_SKILLS = 20;

  private final CatoRecordsUseCase records;
  private final CatoInsightsUseCase insights;
  private final CatoRecords store;

  public CatoCvService(CatoRecordsUseCase records, CatoInsightsUseCase insights, CatoRecords store) {
    this.records = records;
    this.insights = insights;
    this.store = store;
  }

  /**
   * Builds and keeps a CV version.
   *
   * @param body name, target (role or company), description (pasted job description), all optional
   */
  @Transactional
  public ObjectNode build(UUID user, JsonNode body, String createdBy) {
    String target = text(body, "target");
    String description = text(body, "description");
    if (description != null && description.length() > 20000) throw new ValidationException("The job description is too long.");
    String name = text(body, "name");
    if (name == null) name = target == null ? "CV" : "CV for " + target;
    if (name.length() > 160) name = name.substring(0, 160);

    ObjectNode content = content(user, description);
    ObjectNode values = Json.obj().put("name", name).put("createdBy", "cato".equals(createdBy) ? "cato" : "user");
    if (target != null) values.put("target", target.length() > 200 ? target.substring(0, 200) : target);
    if (description != null) values.put("description", description);
    values.put("content", content.toString());
    values.put("builtFrom", content.remove("_builtFrom").toString());
    values.put("source", "cato".equals(createdBy) ? "chat" : "manual");
    ObjectNode row = store.insert(CatoTable.CV_VERSION.table, user, values);
    return row;
  }

  /** Replaces a version's content after the user edited it; the shape is checked, not the words. */
  @Transactional
  public ObjectNode saveContent(UUID user, UUID id, JsonNode content) {
    records.get(user, CatoTable.CV_VERSION, id);
    if (content == null || !content.isObject()) throw new ValidationException("Send the CV as an object.");
    if (content.toString().length() > 200_000) throw new ValidationException("The CV is too long.");
    return store.update(CatoTable.CV_VERSION.table, user, id, Json.obj().put("content", content.toString())).orElseThrow();
  }

  /** The CV as plain text, for copying or printing. */
  public static String plainText(JsonNode content) {
    StringBuilder sb = new StringBuilder();
    JsonNode h = content.path("header");
    if (h.hasNonNull("headline")) sb.append(h.get("headline").asText()).append('\n');
    List<String> line = new ArrayList<>();
    if (h.hasNonNull("location")) line.add(h.get("location").asText());
    h.path("links").forEach(l -> line.add(l.asText()));
    if (!line.isEmpty()) sb.append(String.join(" · ", line)).append('\n');
    if (content.hasNonNull("summary")) sb.append('\n').append(content.get("summary").asText()).append('\n');
    if (!content.path("experience").isEmpty()) {
      sb.append("\nEXPERIENCE\n");
      for (JsonNode j : content.path("experience")) {
        sb.append(j.path("title").asText()).append(", ").append(j.path("employer").asText());
        sb.append(" (").append(j.path("from").asText("")).append(" – ").append(j.path("to").asText("now")).append(")\n");
        j.path("bullets").forEach(b -> sb.append("- ").append(b.asText()).append('\n'));
      }
    }
    if (!content.path("projects").isEmpty()) {
      sb.append("\nPROJECTS\n");
      for (JsonNode p : content.path("projects")) {
        sb.append(p.path("name").asText());
        if (p.hasNonNull("role")) sb.append(", ").append(p.get("role").asText());
        if (p.hasNonNull("outcome")) sb.append(": ").append(p.get("outcome").asText());
        sb.append('\n');
      }
    }
    if (!content.path("achievements").isEmpty()) {
      sb.append("\nACHIEVEMENTS\n");
      content.path("achievements").forEach(a -> sb.append("- ").append(a.path("title").asText())
          .append(a.hasNonNull("metricText") ? " (" + a.get("metricText").asText() + ")" : "").append('\n'));
    }
    if (!content.path("skills").isEmpty()) {
      List<String> names = new ArrayList<>();
      content.path("skills").forEach(s -> names.add(s.asText()));
      sb.append("\nSKILLS\n").append(String.join(", ", names)).append('\n');
    }
    if (!content.path("education").isEmpty()) {
      sb.append("\nEDUCATION\n");
      content.path("education").forEach(e -> sb.append(String.join(", ", nonBlank(e.path("degree").asText(""),
          e.path("field").asText(""), e.path("institute").asText("")))).append(e.hasNonNull("endYear") ? " (" + e.get("endYear").asText() + ")" : "").append('\n'));
    }
    if (!content.path("certifications").isEmpty()) {
      sb.append("\nCERTIFICATIONS\n");
      content.path("certifications").forEach(c -> sb.append("- ").append(c.path("name").asText())
          .append(c.hasNonNull("issuer") ? ", " + c.get("issuer").asText() : "").append('\n'));
    }
    return sb.toString().strip();
  }

  private static List<String> nonBlank(String... parts) {
    List<String> out = new ArrayList<>();
    for (String p : parts) if (!p.isBlank()) out.add(p);
    return out;
  }

  /** The CV's sections from the record, plus the description match; ids used go in _builtFrom. */
  public ObjectNode content(UUID user, String description) {
    Set<String> words = JobText.words(description);
    ArrayNode used = Json.mapper().createArrayNode();
    ObjectNode out = Json.obj();

    ObjectNode profile = records.profile(user);
    ObjectNode header = out.putObject("header");
    copy(profile, header, "headline", "location");
    header.set("links", profile.path("links").deepCopy());
    header.set("languages", profile.path("languages").deepCopy());
    if (profile.hasNonNull("summary")) out.put("summary", profile.get("summary").asText());
    if (profile.hasNonNull("id")) used.add("cato_profile:" + profile.get("id").asText());

    ArrayNode experience = out.putArray("experience");
    for (ObjectNode j : records.list(user, CatoTable.POSITION)) {
      ObjectNode e = experience.addObject().put("positionId", j.path("id").asText())
          .put("employer", j.path("employer").asText()).put("title", j.path("title").asText());
      if (j.hasNonNull("startMonth")) e.put("from", j.get("startMonth").asText().substring(0, 7));
      if (j.hasNonNull("endMonth")) e.put("to", j.get("endMonth").asText().substring(0, 7));
      copy(j, e, "location");
      List<String> bullets = new ArrayList<>();
      j.path("bullets").forEach(b -> bullets.add(b.asText()));
      if (!words.isEmpty()) bullets.sort(Comparator.comparingInt((String b) -> -JobText.relevance(words, b)));
      ArrayNode arr = e.putArray("bullets");
      bullets.forEach(arr::add);
      used.add("cato_position:" + j.path("id").asText());
    }

    List<ObjectNode> projects = new ArrayList<>(records.list(user, CatoTable.PROJECT));
    projects.sort(Comparator.comparingInt((ObjectNode p) -> -JobText.relevance(words, rowText(p)))
        .thenComparing((ObjectNode p) -> p.path("startMonth").asText(""), Comparator.reverseOrder()));
    ArrayNode proj = out.putArray("projects");
    for (ObjectNode p : projects.subList(0, Math.min(MAX_PROJECTS, projects.size()))) {
      ObjectNode n = proj.addObject().put("projectId", p.path("id").asText()).put("name", p.path("name").asText());
      copy(p, n, "role", "outcome", "description");
      n.set("skills", p.path("skills").deepCopy());
      used.add("cato_project:" + p.path("id").asText());
    }

    List<ObjectNode> wins = new ArrayList<>(records.list(user, CatoTable.ACHIEVEMENT));
    wins.sort(Comparator.comparingInt((ObjectNode a) -> -JobText.relevance(words, rowText(a)))
        .thenComparing((ObjectNode a) -> a.path("onDate").asText(""), Comparator.reverseOrder()));
    ArrayNode ach = out.putArray("achievements");
    for (ObjectNode a : wins.subList(0, Math.min(MAX_WINS, wins.size()))) {
      ObjectNode n = ach.addObject().put("achievementId", a.path("id").asText()).put("title", a.path("title").asText());
      copy(a, n, "metricText", "onDate");
      used.add("cato_achievement:" + a.path("id").asText());
    }

    // Skills: those the description names first, then pinned, then by months of use.
    Map<String, Integer> months = new LinkedHashMap<>();
    for (JsonNode s : insights.skillsMap(user).path("skills")) months.put(s.path("name").asText(), s.path("months").asInt());
    Set<String> pinned = new LinkedHashSet<>();
    records.list(user, CatoTable.SKILL).stream().filter(s -> s.path("top").asBoolean()).forEach(s -> pinned.add(s.path("name").asText()));
    List<String> skills = new ArrayList<>(months.keySet());
    skills.sort(Comparator.comparing((String s) -> !(description != null && JobText.mentions(description, s)))
        .thenComparing(s -> !pinned.contains(s)).thenComparing(s -> -months.getOrDefault(s, 0)));
    ArrayNode sk = out.putArray("skills");
    skills.stream().limit(MAX_SKILLS).forEach(sk::add);

    ArrayNode edu = out.putArray("education");
    for (ObjectNode e : records.list(user, CatoTable.EDUCATION)) {
      ObjectNode n = edu.addObject().put("institute", e.path("institute").asText());
      copy(e, n, "degree", "field", "startYear", "endYear", "gradeText");
      used.add("cato_education:" + e.path("id").asText());
    }
    ArrayNode certs = out.putArray("certifications");
    for (ObjectNode c : records.list(user, CatoTable.CERTIFICATION)) {
      if (List.of("expired", "lapsed").contains(c.path("status").asText())) continue;
      ObjectNode n = certs.addObject().put("name", c.path("name").asText());
      copy(c, n, "issuer", "issuedOn", "expiresOn", "credentialId", "url");
      used.add("cato_certification:" + c.path("id").asText());
    }

    if (description != null) out.set("match", match(user, description, skills));
    out.set("_builtFrom", used);
    return out;
  }

  /** Each requirement line of the description: backed by terms from the record, or not. */
  public ObjectNode match(UUID user, String description, List<String> skillNames) {
    Set<String> terms = new LinkedHashSet<>(skillNames);
    records.list(user, CatoTable.CERTIFICATION).forEach(c -> terms.add(c.path("name").asText()));
    records.list(user, CatoTable.POSITION).forEach(j -> terms.add(j.path("title").asText()));
    records.list(user, CatoTable.EDUCATION).forEach(e -> {
      if (e.hasNonNull("degree")) terms.add(e.get("degree").asText());
      if (e.hasNonNull("field")) terms.add(e.get("field").asText());
    });
    ObjectNode out = Json.obj();
    ArrayNode backed = out.putArray("backed");
    ArrayNode notBacked = out.putArray("notBacked");
    for (String item : JobText.requirements(description)) {
      List<String> by = terms.stream().filter(t -> t != null && t.length() >= 2 && JobText.mentions(item, t)).toList();
      if (by.isEmpty()) notBacked.add(item);
      else backed.addObject().put("item", item).set("by", Json.mapper().valueToTree(by));
    }
    out.put("rule", "A line is backed when a skill, certificate, job title or degree from your record appears in it.");
    return out;
  }

  private static String rowText(JsonNode r) {
    StringBuilder sb = new StringBuilder();
    r.fields().forEachRemaining(e -> {
      if (e.getValue().isTextual()) sb.append(' ').append(e.getValue().asText());
      if (e.getValue().isArray()) e.getValue().forEach(n -> sb.append(' ').append(n.asText()));
    });
    return sb.toString();
  }

  private static void copy(JsonNode from, ObjectNode to, String... fields) {
    for (String f : fields) if (from.hasNonNull(f)) to.set(f, from.get(f));
  }

  private static String text(JsonNode body, String f) {
    return body != null && body.hasNonNull(f) && !body.get(f).asText().isBlank() ? body.get(f).asText().strip() : null;
  }
}
