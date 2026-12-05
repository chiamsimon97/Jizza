package com.jizza.platform.usecase.cato.jobs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.cato.records.CatoRecordsUseCase;
import com.jizza.platform.usecase.cato.records.CatoTable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Interview prep for one application (spec 5.5): the requirement lines backed or not by the record,
 * STAR outlines built only from the user's own projects and wins (a missing part says what to add,
 * never a made-up line), the rounds so far, and the people the user knows at that company.
 */
@Service
public class CatoPrepService {

  static final int MAX_STORIES = 5;

  private final CatoRecordsUseCase records;
  private final CatoCvService cv;

  public CatoPrepService(CatoRecordsUseCase records, CatoCvService cv) {
    this.records = records;
    this.cv = cv;
  }

  @Transactional(readOnly = true)
  public ObjectNode prepare(UUID user, UUID applicationId) {
    ObjectNode app = records.get(user, CatoTable.APPLICATION, applicationId);
    String description = app.path("description").asText("");
    String company = app.path("company").asText();
    ObjectNode out = Json.obj();
    out.putObject("application").put("id", app.path("id").asText()).put("company", company)
        .put("role", app.path("role").asText()).put("stage", app.path("stage").asText(null));

    // Requirement lines against the record.
    List<String> skillNames = new ArrayList<>();
    records.list(user, CatoTable.SKILL).forEach(s -> skillNames.add(s.path("name").asText()));
    if (!description.isBlank()) out.set("match", cv.match(user, description, skillNames));
    else out.put("noDescription", "Paste the job description into the application to see which lines your record backs.");

    // STAR outlines from projects and wins, most relevant first.
    Set<String> words = JobText.words(description.isBlank() ? app.path("role").asText() : description);
    List<ObjectNode> sources = new ArrayList<>();
    records.list(user, CatoTable.PROJECT).forEach(p -> sources.add(p.put("_kind", "project")));
    records.list(user, CatoTable.ACHIEVEMENT).forEach(a -> sources.add(a.put("_kind", "achievement")));
    sources.sort(Comparator.comparingInt((ObjectNode r) -> -JobText.relevance(words, text(r))));
    ArrayNode stories = out.putArray("stories");
    for (ObjectNode r : sources.subList(0, Math.min(MAX_STORIES, sources.size()))) stories.add(star(r));

    // Rounds and updates so far, oldest first.
    ArrayNode rounds = out.putArray("rounds");
    records.list(user, CatoTable.APPLICATION_EVENT).stream()
        .filter(e -> applicationId.toString().equals(e.path("applicationId").asText()))
        .sorted(Comparator.comparing((ObjectNode e) -> e.path("onDate").asText(e.path("createdAt").asText(""))))
        .forEach(e -> {
          ObjectNode n = rounds.addObject().put("kind", e.path("kind").asText());
          for (String f : List.of("onDate", "stage", "roundName", "interviewer", "mode", "prepNotes", "outcome")) {
            if (e.hasNonNull(f)) n.set(f, e.get(f));
          }
        });

    // People the user knows there.
    String key = company.strip().toLowerCase(Locale.ROOT);
    ArrayNode people = out.putArray("people");
    records.list(user, CatoTable.CONTACT).stream()
        .filter(c -> c.path("company").asText("").strip().toLowerCase(Locale.ROOT).equals(key)
            || app.path("referrerContactId").asText("").equals(c.path("id").asText()))
        .forEach(c -> {
          ObjectNode n = people.addObject().put("id", c.path("id").asText()).put("name", c.path("name").asText());
          for (String f : List.of("company", "role", "relation")) if (c.hasNonNull(f)) n.set(f, c.get(f));
        });
    out.put("rule", "Stories use only your own projects and wins. A part marked \"Add\" is missing from the record.");
    return out;
  }

  /** A STAR outline from one row; parts the row does not hold say what to add. */
  static ObjectNode star(ObjectNode r) {
    boolean project = "project".equals(r.path("_kind").asText());
    ObjectNode n = Json.obj().put("from", project ? "project" : "achievement").put("id", r.path("id").asText())
        .put("title", project ? r.path("name").asText() : r.path("title").asText());
    String situation = project ? r.path("description").asText(null) : null;
    String task = project ? r.path("role").asText(null) : null;
    String action = project ? null : r.path("detail").asText(null);
    String result = project ? r.path("outcome").asText(null) : r.path("metricText").asText(null);
    n.put("situation", or(situation, "Add: where this was and what the problem was."));
    n.put("task", or(task, "Add: what you were responsible for."));
    n.put("action", or(action, "Add: the steps you took."));
    n.put("result", or(result, "Add: the outcome, with a number if you have one."));
    if (r.has("skills")) n.set("skills", r.get("skills"));
    return n;
  }

  private static String or(String v, String missing) {
    return v == null || v.isBlank() ? missing : v;
  }

  private static String text(JsonNode r) {
    StringBuilder sb = new StringBuilder();
    r.fields().forEachRemaining(e -> {
      if (e.getValue().isTextual()) sb.append(' ').append(e.getValue().asText());
      if (e.getValue().isArray()) e.getValue().forEach(x -> sb.append(' ').append(x.asText()));
    });
    return sb.toString();
  }
}
