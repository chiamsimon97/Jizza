package com.jizza.engine.knowledge.recipes;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.knowledge.RecipeTemplates;
import com.jizza.engine.api.knowledge.Recipes;
import com.jizza.engine.api.util.Json;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** {@link RecipeTemplates} over {@code org_recipe_templates}. */
@Service
public class JdbcRecipeTemplates implements RecipeTemplates {

  private static final String COLUMNS = """
      id, workspace_id, name, when_to_use, steps, answer_format, apps::text, version, published,
      updated_at from org_recipe_templates""";

  private final JdbcTemplate jdbc;

  public JdbcRecipeTemplates(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public List<Template> list(UUID workspaceId) {
    return jdbc.query("select " + COLUMNS + " where workspace_id = ? order by name",
        (rs, i) -> row(rs), workspaceId);
  }

  @Override
  public Optional<Template> find(UUID templateId) {
    return jdbc.query("select " + COLUMNS + " where id = ?", (rs, i) -> row(rs), templateId)
        .stream().findFirst();
  }

  @Override
  public List<Template> published(Collection<UUID> workspaceIds) {
    if (workspaceIds == null || workspaceIds.isEmpty()) return List.of();
    return jdbc.query("select " + COLUMNS + " where published and workspace_id = any(?) order by name",
        (rs, i) -> row(rs), (Object) workspaceIds.toArray(new UUID[0]));
  }

  @Override
  public Template create(UUID workspaceId, UUID userId, Recipes.Draft d) {
    UUID id = jdbc.queryForObject("""
        insert into org_recipe_templates (workspace_id, name, when_to_use, steps, answer_format, apps, created_by)
        values (?, ?, ?, ?, ?, ?::jsonb, ?) returning id""", UUID.class, workspaceId, d.name(),
        d.whenToUse(), d.steps(), d.answerFormat(), Json.write(d.apps() == null ? List.of() : d.apps()),
        userId);
    return find(id).orElseThrow();
  }

  @Override
  public Template update(UUID templateId, Recipes.Draft d) {
    Template t = find(templateId).orElseThrow(() -> new NotFoundException("Recipe template", templateId));
    String name = d.name() == null ? t.name() : d.name();
    String when = d.whenToUse() == null ? t.whenToUse() : d.whenToUse();
    String steps = d.steps() == null ? t.steps() : d.steps();
    String format = d.answerFormat() == null ? t.answerFormat() : d.answerFormat();
    List<String> apps = d.apps() == null ? t.apps() : d.apps();
    boolean changed = !name.equals(t.name()) || !when.equals(t.whenToUse()) || !steps.equals(t.steps())
        || !Objects.equals(format, t.answerFormat()) || !apps.equals(t.apps());
    if (!changed) return t;
    jdbc.update("""
        update org_recipe_templates set name = ?, when_to_use = ?, steps = ?, answer_format = ?,
               apps = ?::jsonb, version = version + 1, updated_at = now() where id = ?""",
        name, when, steps, format, Json.write(apps), templateId);
    return find(templateId).orElseThrow();
  }

  @Override
  public Template setPublished(UUID templateId, boolean published) {
    jdbc.update("update org_recipe_templates set published = ?, updated_at = now() where id = ?",
        published, templateId);
    return find(templateId).orElseThrow(() -> new NotFoundException("Recipe template", templateId));
  }

  @Override
  public void delete(UUID templateId) {
    jdbc.update("delete from org_recipe_templates where id = ?", templateId);
  }

  @Override
  public List<UUID> copiedTo(UUID userId, UUID templateId) {
    return jdbc.queryForList("select agent_id from recipes where user_id = ? and template_id = ?",
        UUID.class, userId, templateId);
  }

  private static Template row(ResultSet rs) throws SQLException {
    List<String> apps = new ArrayList<>();
    JsonNode node = Json.read(rs.getString(7));
    if (node != null) node.forEach(a -> apps.add(a.asText()));
    return new Template(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
        rs.getString(4), rs.getString(5), rs.getString(6), List.copyOf(apps), rs.getInt(8),
        rs.getBoolean(9), rs.getTimestamp(10).toInstant());
  }
}
