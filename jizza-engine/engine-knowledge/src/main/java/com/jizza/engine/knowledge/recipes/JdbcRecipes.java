package com.jizza.engine.knowledge.recipes;

import com.fasterxml.jackson.databind.JsonNode;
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

/** {@link Recipes} over the {@code recipes} table. Matching is by shared words, nothing more. */
@Service
public class JdbcRecipes implements Recipes {

  static final int MAX_TEXT = 4_000;

  private static final Set<String> STOP = Set.of("the", "and", "for", "with", "that", "this",
      "from", "into", "about", "when", "what", "your", "you", "are", "can", "please", "make",
      "want", "need", "use", "get", "have", "will", "would", "could", "should", "how", "who",
      "my", "me", "a", "an", "of", "to", "in", "on", "it", "is", "be", "do", "or");

  private static final String COLUMNS = """
      id, agent_id, name, when_to_use, steps, answer_format, apps::text, enabled, uses,
      last_used_at, updated_at from recipes""";

  private final JdbcTemplate jdbc;

  public JdbcRecipes(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public List<Recipe> list(UUID userId, UUID agentId) {
    ownedAgent(userId, agentId);
    return jdbc.query("select " + COLUMNS + " where agent_id = ? and user_id = ? order by name",
        (rs, i) -> row(rs), agentId, userId);
  }

  private Recipe owned(UUID userId, UUID id) {
    return jdbc.query("select " + COLUMNS + " where id = ? and user_id = ?", (rs, i) -> row(rs),
        id, userId).stream().findFirst().orElseThrow(() -> new NotFoundException("Recipe", id));
  }

  private void ownedAgent(UUID userId, UUID agentId) {
    Integer n = jdbc.queryForObject("select count(*) from agents where id = ? and user_id = ?",
        Integer.class, agentId, userId);
    if (n == null || n == 0) throw new NotFoundException("Agent", agentId);
  }

  @Override
  public Recipe create(UUID userId, UUID agentId, Draft d) {
    ownedAgent(userId, agentId);
    if (d == null || blank(d.name())) throw new ValidationException("Give the recipe a name");
    if (blank(d.whenToUse())) throw new ValidationException("Say when the agent should use it");
    if (blank(d.steps())) throw new ValidationException("Write the steps, in your own words");
    UUID id = jdbc.queryForObject("""
        insert into recipes (user_id, agent_id, name, when_to_use, steps, answer_format, apps, enabled)
        values (?, ?, ?, ?, ?, ?, ?::jsonb, ?) returning id""", UUID.class, userId, agentId,
        text(d.name(), 120), text(d.whenToUse(), MAX_TEXT), text(d.steps(), MAX_TEXT),
        blank(d.answerFormat()) ? null : text(d.answerFormat(), MAX_TEXT), apps(d.apps()),
        d.enabled() == null || d.enabled());
    return owned(userId, id);
  }

  @Override
  public Recipe update(UUID userId, UUID recipeId, Draft d) {
    Recipe r = owned(userId, recipeId);
    if (d == null) return r;
    jdbc.update("""
        update recipes set name = ?, when_to_use = ?, steps = ?, answer_format = ?, apps = ?::jsonb,
               enabled = ?, updated_at = now() where id = ? and user_id = ?""",
        d.name() == null ? r.name() : nonBlank(d.name(), 120, "Give the recipe a name"),
        d.whenToUse() == null ? r.whenToUse() : nonBlank(d.whenToUse(), MAX_TEXT, "Say when the agent should use it"),
        d.steps() == null ? r.steps() : nonBlank(d.steps(), MAX_TEXT, "Write the steps, in your own words"),
        d.answerFormat() == null ? r.answerFormat() : blank(d.answerFormat()) ? null : text(d.answerFormat(), MAX_TEXT),
        apps(d.apps() == null ? r.apps() : d.apps()),
        d.enabled() == null ? r.enabled() : d.enabled(), recipeId, userId);
    return owned(userId, recipeId);
  }

  @Override
  public void delete(UUID userId, UUID recipeId) {
    owned(userId, recipeId);
    jdbc.update("delete from recipes where id = ? and user_id = ?", recipeId, userId);
  }

  @Override
  public Optional<Recipe> match(UUID agentId, String request) {
    if (request == null || request.isBlank()) return Optional.empty();
    List<Recipe> candidates = jdbc.query("select " + COLUMNS + " where agent_id = ? and enabled",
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
    List<String> apps = new ArrayList<>();
    JsonNode a = Json.read(rs.getString(7));
    if (a != null && a.isArray()) a.forEach(n -> apps.add(n.asText()));
    Timestamp used = rs.getTimestamp(10);
    return new Recipe(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
        rs.getString(4), rs.getString(5), rs.getString(6), apps, rs.getBoolean(8), rs.getInt(9),
        used == null ? null : used.toInstant(), rs.getTimestamp(11).toInstant());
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
