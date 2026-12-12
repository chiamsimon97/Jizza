package com.jizza.engine.knowledge.recipes;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.error.ConflictException;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.knowledge.Recipes;
import com.jizza.engine.api.util.Json;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link Recipes} over the {@code recipes} table, with every change kept in {@code
 * recipe_versions}. Matching is by shared words, nothing more.
 */
@Service
public class JdbcRecipes implements Recipes {

  static final int MAX_TEXT = 4_000;

  private static final Set<String> STOP = Set.of("the", "and", "for", "with", "that", "this",
      "from", "into", "about", "when", "what", "your", "you", "are", "can", "please", "make",
      "want", "need", "use", "get", "have", "will", "would", "could", "should", "how", "who",
      "my", "me", "a", "an", "of", "to", "in", "on", "it", "is", "be", "do", "or");

  private static final String COLUMNS = """
      r.id, r.agent_id, r.name, r.when_to_use, r.steps, r.answer_format, r.apps::text, r.enabled,
      r.uses, r.last_used_at, r.updated_at, r.version, r.source, r.locked,
      (r.enabled and coalesce(r.last_used_at, r.created_at) < now() - make_interval(days => %d)) as unused,
      r.template_id, r.template_version,
      (select t.version from org_recipe_templates t where t.id = r.template_id and t.published) as template_latest
      from recipes r""".formatted(UNUSED_AFTER_DAYS);

  private final JdbcTemplate jdbc;

  public JdbcRecipes(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public List<Recipe> list(UUID userId, UUID agentId) {
    ownedAgent(userId, agentId);
    return jdbc.query("select " + COLUMNS + " where r.agent_id = ? and r.user_id = ? order by r.name",
        (rs, i) -> row(rs), agentId, userId);
  }

  @Override
  public Recipe get(UUID userId, UUID recipeId) {
    return owned(userId, recipeId);
  }

  private Recipe owned(UUID userId, UUID id) {
    return jdbc.query("select " + COLUMNS + " where r.id = ? and r.user_id = ?", (rs, i) -> row(rs),
        id, userId).stream().findFirst().orElseThrow(() -> new NotFoundException("Recipe", id));
  }

  private void ownedAgent(UUID userId, UUID agentId) {
    Integer n = jdbc.queryForObject("select count(*) from agents where id = ? and user_id = ?",
        Integer.class, agentId, userId);
    if (n == null || n == 0) throw new NotFoundException("Agent", agentId);
  }

  @Override
  public Recipe create(UUID userId, UUID agentId, Draft d) {
    return add(userId, agentId, d, PERSON, null, null, null);
  }

  @Override
  @Transactional
  public Recipe add(UUID userId, UUID agentId, Draft d, String source, String reason,
                    UUID templateId, Integer templateVersion) {
    ownedAgent(userId, agentId);
    if (d == null || blank(d.name())) throw new ValidationException("Give the recipe a name");
    if (blank(d.whenToUse())) throw new ValidationException("Say when the agent should use it");
    if (blank(d.steps())) throw new ValidationException("Write the steps, in your own words");
    UUID id = jdbc.queryForObject("""
        insert into recipes (user_id, agent_id, name, when_to_use, steps, answer_format, apps, enabled,
                             source, locked, template_id, template_version)
        values (?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?) returning id""", UUID.class, userId, agentId,
        text(d.name(), 120), text(d.whenToUse(), MAX_TEXT), text(d.steps(), MAX_TEXT),
        blank(d.answerFormat()) ? null : text(d.answerFormat(), MAX_TEXT), apps(d.apps()),
        d.enabled() == null || d.enabled(), source(source), Boolean.TRUE.equals(d.locked()),
        templateId, templateVersion);
    snapshot(id, source(source), reason);
    return owned(userId, id);
  }

  @Override
  @Transactional
  public Recipe update(UUID userId, UUID recipeId, Draft d) {
    Recipe r = owned(userId, recipeId);
    if (d == null) return r;
    boolean textChanged = write(r, d, recipeId, userId);
    if (d.locked() != null && d.locked() != r.locked()) {
      jdbc.update("update recipes set locked = ? where id = ? and user_id = ?", d.locked(), recipeId, userId);
    }
    if (textChanged) snapshot(recipeId, PERSON, null);
    return owned(userId, recipeId);
  }

  @Override
  @Transactional
  public Recipe revise(UUID userId, UUID recipeId, int expectedVersion, Draft d, String source,
                       String reason, Integer templateVersion) {
    Recipe r = owned(userId, recipeId);
    if (r.locked()) {
      throw new ConflictException("“" + r.name() + "” is locked, so suggestions and updates leave it as it is");
    }
    if (r.version() != expectedVersion) {
      throw new ConflictException("“" + r.name() + "” changed since this was suggested");
    }
    if (d != null && write(r, new Draft(d.name(), d.whenToUse(), d.steps(), d.answerFormat(), d.apps(), null),
        recipeId, userId)) {
      snapshot(recipeId, source(source), reason);
    }
    if (templateVersion != null) {
      jdbc.update("update recipes set template_version = ? where id = ? and user_id = ?",
          templateVersion, recipeId, userId);
    }
    return owned(userId, recipeId);
  }

  @Override
  public List<Version> history(UUID userId, UUID recipeId) {
    owned(userId, recipeId);
    return jdbc.query("""
        select version, name, when_to_use, steps, answer_format, apps::text, source, reason, created_at
          from recipe_versions where recipe_id = ? order by version desc""", (rs, i) -> new Version(
        rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
        appsOf(rs.getString(6)), rs.getString(7), rs.getString(8), rs.getTimestamp(9).toInstant()), recipeId);
  }

  @Override
  @Transactional
  public Recipe restore(UUID userId, UUID recipeId, int version) {
    Recipe r = owned(userId, recipeId);
    Version v = history(userId, recipeId).stream().filter(x -> x.version() == version).findFirst()
        .orElseThrow(() -> new NotFoundException("Recipe version", version));
    if (write(r, new Draft(v.name(), v.whenToUse(), v.steps(), v.answerFormat() == null ? "" : v.answerFormat(),
        v.apps(), null), recipeId, userId)) {
      snapshot(recipeId, PERSON, "Restored version " + version);
    }
    return owned(userId, recipeId);
  }

  @Override
  public void delete(UUID userId, UUID recipeId) {
    owned(userId, recipeId);
    jdbc.update("delete from recipes where id = ? and user_id = ?", recipeId, userId);
  }

  @Override
  public List<Recipe> forAgent(UUID agentId) {
    return jdbc.query("select " + COLUMNS + " where r.agent_id = ? and r.enabled order by r.name",
        (rs, i) -> row(rs), agentId);
  }

  /** Applies a draft; true when the text changed, which bumps the version. */
  private boolean write(Recipe r, Draft d, UUID recipeId, UUID userId) {
    String name = d.name() == null ? r.name() : nonBlank(d.name(), 120, "Give the recipe a name");
    String when = d.whenToUse() == null ? r.whenToUse() : nonBlank(d.whenToUse(), MAX_TEXT, "Say when the agent should use it");
    String steps = d.steps() == null ? r.steps() : nonBlank(d.steps(), MAX_TEXT, "Write the steps, in your own words");
    String format = d.answerFormat() == null ? r.answerFormat() : blank(d.answerFormat()) ? null : text(d.answerFormat(), MAX_TEXT);
    String apps = apps(d.apps() == null ? r.apps() : d.apps());
    boolean enabled = d.enabled() == null ? r.enabled() : d.enabled();
    boolean textChanged = !name.equals(r.name()) || !when.equals(r.whenToUse()) || !steps.equals(r.steps())
        || !java.util.Objects.equals(format, r.answerFormat()) || !apps.equals(apps(r.apps()));
    jdbc.update("""
        update recipes set name = ?, when_to_use = ?, steps = ?, answer_format = ?, apps = ?::jsonb,
               enabled = ?, version = version + ?, updated_at = now() where id = ? and user_id = ?""",
        name, when, steps, format, apps, enabled, textChanged ? 1 : 0, recipeId, userId);
    return textChanged;
  }

  /** Keeps the recipe's text as it now stands, under its current version number. */
  private void snapshot(UUID recipeId, String source, String reason) {
    jdbc.update("""
        insert into recipe_versions (recipe_id, version, name, when_to_use, steps, answer_format, apps, source, reason)
        select id, version, name, when_to_use, steps, answer_format, apps, ?, ? from recipes where id = ?
        on conflict (recipe_id, version) do nothing""", source, reason == null ? null : text(reason, 600), recipeId);
  }

  private static String source(String source) {
    return REVIEW.equals(source) || ORG.equals(source) ? source : PERSON;
  }

  @Override
  public Optional<Recipe> match(UUID agentId, String request) {
    if (request == null || request.isBlank()) return Optional.empty();
    List<Recipe> candidates = jdbc.query("select " + COLUMNS + " where r.agent_id = ? and r.enabled",
        (rs, i) -> row(rs), agentId);
    return best(candidates, request);
  }

  /**
   * The recipe whose name the request mentions, or else the one sharing the most words with its
   * name and "when to use" (at least two), first by name on a tie.
   */
  static Optional<Recipe> best(List<Recipe> candidates, String request) {
    String lower = request.toLowerCase(Locale.ROOT);
    for (Recipe r : candidates) {
      if (r.name().length() >= 4 && lower.contains(r.name().toLowerCase(Locale.ROOT))) return Optional.of(r);
    }
    Set<String> asked = words(request);
    Recipe best = null;
    int bestScore = 1;
    for (Recipe r : candidates) {
      Set<String> about = words(r.name() + " " + r.whenToUse());
      about.retainAll(asked);
      if (about.size() > bestScore) {
        best = r;
        bestScore = about.size();
      }
    }
    return Optional.ofNullable(best);
  }

  static Set<String> words(String text) {
    Set<String> out = new HashSet<>();
    for (String w : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
      if (w.length() < 3 || STOP.contains(w)) continue;
      out.add(w.endsWith("s") && w.length() > 4 ? w.substring(0, w.length() - 1) : w);
    }
    return out;
  }

  @Override
  public void used(UUID recipeId) {
    jdbc.update("update recipes set uses = uses + 1, last_used_at = now() where id = ?", recipeId);
  }

  private static Recipe row(ResultSet rs) throws SQLException {
    Timestamp used = rs.getTimestamp(10);
    return new Recipe(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
        rs.getString(4), rs.getString(5), rs.getString(6), appsOf(rs.getString(7)), rs.getBoolean(8),
        rs.getInt(9), used == null ? null : used.toInstant(), rs.getTimestamp(11).toInstant(),
        rs.getInt(12), rs.getString(13), rs.getBoolean(14), rs.getBoolean(15),
        rs.getObject(16, UUID.class), (Integer) rs.getObject(17), (Integer) rs.getObject(18));
  }

  private static List<String> appsOf(String json) {
    List<String> apps = new ArrayList<>();
    JsonNode a = Json.read(json);
    if (a != null && a.isArray()) a.forEach(n -> apps.add(n.asText()));
    return apps;
  }

  private static String apps(List<String> apps) {
    if (apps == null) return "[]";
    var out = Json.mapper().createArrayNode();
    apps.stream().filter(x -> x != null && !x.isBlank()).map(String::strip).distinct().limit(20)
        .forEach(out::add);
    return Json.write(out);
  }

  private static boolean blank(String s) {
    return s == null || s.isBlank();
  }

  private static String text(String s, int max) {
    String t = s.strip();
    if (t.length() > max) throw new ValidationException("Keep it under " + max + " characters");
    return t;
  }

  private static String nonBlank(String s, int max, String message) {
    if (blank(s)) throw new ValidationException(message);
    return text(s, max);
  }
}
