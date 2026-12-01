package com.jizza.engine.infra.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.blueprint.BlueprintStore;
import com.jizza.engine.api.util.Json;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@link BlueprintStore} on {@code org_blueprint} and {@code org_blueprint_version}, in plain SQL. */
@Service
public class JdbcBlueprintStore implements BlueprintStore {

  private static final String BP = """
      id, workspace_id, owner_unit_id, name, description, kind, status, current_version, number_prefix,
      start_rule::text, allow_confidential, template_origin, created_by_user_id, created_by_name,
      created_at, updated_at, version""";
  private static final String VER = """
      id, workspace_id, blueprint_id, version, graph::text, start_form::text, hand_back::text, defaults::text,
      published_at, published_by_user_id, published_by_name, check_report::text, updated_at""";

  private final JdbcTemplate jdbc;

  public JdbcBlueprintStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  @Transactional(readOnly = true)
  public List<Blueprint> blueprints(UUID ws) {
    return jdbc.query("select " + BP + " from org_blueprint where workspace_id = ? order by lower(name)",
        JdbcBlueprintStore::blueprint, ws);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Blueprint> blueprint(UUID ws, UUID id) {
    return jdbc.query("select " + BP + " from org_blueprint where workspace_id = ? and id = ?",
        JdbcBlueprintStore::blueprint, ws, id).stream().findFirst();
  }

  @Override
  @Transactional
  public Blueprint insertBlueprint(UUID ws, UUID ownerUnitId, String name, String description, String kind,
                                   String numberPrefix, JsonNode startRule, boolean allowConfidential,
                                   String templateOrigin, UUID createdByUserId, String createdByName) {
    UUID id = jdbc.queryForObject("""
        insert into org_blueprint (workspace_id, owner_unit_id, name, description, kind, number_prefix, start_rule,
          allow_confidential, template_origin, created_by_user_id, created_by_name)
        values (?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?) returning id""", UUID.class, ws, ownerUnitId, name,
        description == null ? "" : description, kind, numberPrefix, Json.write(startRule), allowConfidential,
        templateOrigin, createdByUserId, createdByName);
    return blueprint(ws, id).orElseThrow();
  }

  @Override
  @Transactional
  public Blueprint updateBlueprint(UUID ws, UUID id, String name, String description, String numberPrefix,
                                   JsonNode startRule, boolean allowConfidential) {
    jdbc.update("""
        update org_blueprint set name = ?, description = ?, number_prefix = ?, start_rule = ?::jsonb,
          allow_confidential = ?, updated_at = now(), version = version + 1
         where workspace_id = ? and id = ?""", name, description == null ? "" : description, numberPrefix,
        Json.write(startRule), allowConfidential, ws, id);
    return blueprint(ws, id).orElseThrow();
  }

  @Override
  @Transactional
  public void archiveBlueprint(UUID ws, UUID id) {
    jdbc.update("update org_blueprint set status = 'archived', updated_at = now(), version = version + 1 "
        + "where workspace_id = ? and id = ?", ws, id);
  }

  // ── Versions ──────────────────────────────────────────────────────────────

  @Override
  @Transactional(readOnly = true)
  public Optional<Version> draft(UUID ws, UUID blueprintId) {
    return jdbc.query("select " + VER + " from org_blueprint_version where workspace_id = ? and blueprint_id = ? "
        + "and published_at is null", JdbcBlueprintStore::version, ws, blueprintId).stream().findFirst();
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Version> version(UUID ws, UUID blueprintId, int version) {
    return jdbc.query("select " + VER + " from org_blueprint_version where workspace_id = ? and blueprint_id = ? "
        + "and version = ?", JdbcBlueprintStore::version, ws, blueprintId, version).stream().findFirst();
  }

  @Override
  @Transactional(readOnly = true)
  public List<Version> versions(UUID ws, UUID blueprintId) {
    return jdbc.query("select " + VER + " from org_blueprint_version where workspace_id = ? and blueprint_id = ? "
        + "and published_at is not null order by version desc", JdbcBlueprintStore::version, ws, blueprintId);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Version> currentVersions(UUID ws) {
    return jdbc.query("select " + prefixed("v") + " from org_blueprint_version v join org_blueprint b "
        + "on b.id = v.blueprint_id and b.current_version = v.version where v.workspace_id = ? "
        + "and b.status = 'published' order by b.name", JdbcBlueprintStore::version, ws);
  }

  @Override
  @Transactional
  public Version saveDraft(UUID ws, UUID blueprintId, JsonNode graph, JsonNode startForm, JsonNode handBack,
                           JsonNode defaults, JsonNode checkReport) {
    int updated = jdbc.update("""
        update org_blueprint_version set graph = ?::jsonb, start_form = ?::jsonb, hand_back = ?::jsonb,
          defaults = ?::jsonb, check_report = ?::jsonb, updated_at = now()
         where workspace_id = ? and blueprint_id = ? and published_at is null""", Json.write(graph),
        Json.write(startForm), Json.write(handBack), Json.write(defaults),
        checkReport == null ? null : Json.write(checkReport), ws, blueprintId);
    if (updated == 0) {
      jdbc.update("""
          insert into org_blueprint_version (workspace_id, blueprint_id, version, graph, start_form, hand_back,
            defaults, check_report)
          values (?, ?, (select coalesce(max(version), 0) + 1 from org_blueprint_version where blueprint_id = ?),
            ?::jsonb, ?::jsonb, ?::jsonb, ?::jsonb, ?::jsonb)""", ws, blueprintId, blueprintId,
          Json.write(graph), Json.write(startForm), Json.write(handBack), Json.write(defaults),
          checkReport == null ? null : Json.write(checkReport));
    }
    jdbc.update("update org_blueprint set updated_at = now() where workspace_id = ? and id = ?", ws, blueprintId);
    return draft(ws, blueprintId).orElseThrow();
  }

  @Override
  @Transactional
  public void discardDraft(UUID ws, UUID blueprintId) {
    jdbc.update("delete from org_blueprint_version where workspace_id = ? and blueprint_id = ? "
        + "and published_at is null", ws, blueprintId);
  }

  @Override
  @Transactional
  public Version publishDraft(UUID ws, UUID blueprintId, UUID publishedByUserId, String publishedByName,
                              JsonNode checkReport) {
    jdbc.update("""
        update org_blueprint_version set published_at = now(), published_by_user_id = ?, published_by_name = ?,
          check_report = ?::jsonb, updated_at = now()
         where workspace_id = ? and blueprint_id = ? and published_at is null""", publishedByUserId,
        publishedByName, checkReport == null ? null : Json.write(checkReport), ws, blueprintId);
    Integer version = jdbc.queryForObject("select max(version) from org_blueprint_version "
        + "where workspace_id = ? and blueprint_id = ? and published_at is not null", Integer.class, ws, blueprintId);
    jdbc.update("update org_blueprint set status = 'published', current_version = ?, updated_at = now(), "
        + "version = version + 1 where workspace_id = ? and id = ?", version, ws, blueprintId);
    return version(ws, blueprintId, version).orElseThrow();
  }

  private static String prefixed(String alias) {
    StringBuilder sb = new StringBuilder();
    for (String col : VER.replace("\n", " ").split(",")) {
      if (sb.length() > 0) sb.append(", ");
      sb.append(alias).append('.').append(col.trim());
    }
    return sb.toString();
  }

  private static Blueprint blueprint(ResultSet rs, int i) throws SQLException {
    return new Blueprint(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
        rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7), (Integer) rs.getObject(8),
        rs.getString(9), Json.read(rs.getString(10)), rs.getBoolean(11), rs.getString(12),
        rs.getObject(13, UUID.class), rs.getString(14), rs.getTimestamp(15).toInstant(),
        rs.getTimestamp(16).toInstant(), rs.getLong(17));
  }

  private static Version version(ResultSet rs, int i) throws SQLException {
    var published = rs.getTimestamp(9);
    return new Version(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
        rs.getInt(4), Json.read(rs.getString(5)), Json.read(rs.getString(6)), Json.read(rs.getString(7)),
        Json.read(rs.getString(8)), published == null ? null : published.toInstant(),
        rs.getObject(10, UUID.class), rs.getString(11), Json.read(rs.getString(12)),
        rs.getTimestamp(13).toInstant());
  }
}
