package com.jizza.engine.infra.modules;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.modules.ModuleStore;
import com.jizza.engine.api.util.Json;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** {@link ModuleStore} over the V123 tables. */
@Component
public class JdbcModuleStore implements ModuleStore {

  private static final String MODULE = "id, user_id, agent_id, name, icon, theme, position, org_id, org_status, "
      + "org_note, org_requested_at, org_reviewed_by, org_reviewed_at, built_by, created_at, updated_at";
  private static final String PAGE = "id, module_id, slug, title, position, draft, published, published_version, "
      + "published_at, updated_at, approved_version";
  private static final String TYPE = "id, user_id, agent_id, name, description, fields, key_fields, tags, "
      + "classification, source, stores_rows, created_at, updated_at";
  private static final String ROW = "id, record_type_id, user_id, data, key_hash, created_at, updated_at";

  private final JdbcTemplate jdbc;

  public JdbcModuleStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  private static Instant at(Timestamp t) {
    return t == null ? null : t.toInstant();
  }

  private static JsonNode json(String s) {
    return s == null ? null : Json.read(s);
  }

  private static String text(JsonNode n) {
    return n == null || n.isNull() || n.isMissingNode() ? null : Json.write(n);
  }

  private static Module module(ResultSet rs, int i) throws SQLException {
    return new Module(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
        rs.getString(4), rs.getString(5), json(rs.getString(6)), rs.getInt(7), rs.getObject(8, UUID.class),
        rs.getString(9), rs.getString(10), at(rs.getTimestamp(11)), rs.getObject(12, UUID.class),
        at(rs.getTimestamp(13)), rs.getString(14), at(rs.getTimestamp(15)), at(rs.getTimestamp(16)));
  }

  private static Page page(ResultSet rs, int i) throws SQLException {
    return new Page(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4),
        rs.getInt(5), json(rs.getString(6)), json(rs.getString(7)), rs.getInt(8), at(rs.getTimestamp(9)),
        at(rs.getTimestamp(10)), rs.getObject(11, Integer.class));
  }

  private static RecordType type(ResultSet rs, int i) throws SQLException {
    return new RecordType(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
        rs.getString(4), rs.getString(5), json(rs.getString(6)), json(rs.getString(7)), json(rs.getString(8)),
        rs.getString(9), json(rs.getString(10)), rs.getBoolean(11), at(rs.getTimestamp(12)),
        at(rs.getTimestamp(13)));
  }

  private static Row row(ResultSet rs, int i) throws SQLException {
    return new Row(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
        json(rs.getString(4)), rs.getString(5), at(rs.getTimestamp(6)), at(rs.getTimestamp(7)));
  }

  // ── Modules ─────────────────────────────────────────────────────────────────

  @Override
  @Transactional(readOnly = true)
  public List<Module> modules(UUID userId) {
    return jdbc.query("select " + MODULE + " from module where user_id = ? order by position, created_at",
        JdbcModuleStore::module, userId);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Module> orgModules(UUID orgId, String status) {
    return jdbc.query("select " + MODULE + " from module where org_id = ? and org_status = ? order by org_requested_at",
        JdbcModuleStore::module, orgId, status);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Module> module(UUID id) {
    return jdbc.query("select " + MODULE + " from module where id = ?", JdbcModuleStore::module, id)
        .stream().findFirst();
  }

  @Override
  @Transactional
  public Module insertModule(UUID userId, UUID agentId, String name, String icon, JsonNode theme, String builtBy) {
    Integer next = jdbc.queryForObject("select coalesce(max(position) + 1, 0) from module where user_id = ? and agent_id = ?",
        Integer.class, userId, agentId);
    return jdbc.queryForObject("insert into module (user_id, agent_id, name, icon, theme, position, built_by) "
            + "values (?, ?, ?, ?, ?::jsonb, ?, ?) returning " + MODULE, JdbcModuleStore::module,
        userId, agentId, name, icon, theme == null ? "{}" : Json.write(theme), next == null ? 0 : next, builtBy);
  }

  @Override
  @Transactional
  public Module updateModule(UUID id, String name, String icon, JsonNode theme, Integer position) {
    return jdbc.queryForObject("""
        update module set name = coalesce(?, name), icon = coalesce(?, icon),
          theme = coalesce(?::jsonb, theme), position = coalesce(?, position), updated_at = now()
        where id = ? returning\s""" + MODULE, JdbcModuleStore::module, name, icon, text(theme), position, id);
  }

  @Override
  @Transactional
  public Module setOrg(UUID id, UUID orgId, String status, String note, UUID reviewedBy) {
    boolean request = "pending".equals(status);
    return jdbc.queryForObject("""
        update module set org_id = ?, org_status = ?, org_note = ?,
          org_requested_at = case when ? then now() else org_requested_at end,
          org_reviewed_by = ?, org_reviewed_at = case when ? then null else now() end, updated_at = now()
        where id = ? returning\s""" + MODULE, JdbcModuleStore::module,
        orgId, status, note, request, request ? null : reviewedBy, request || status == null, id);
  }

  @Override
  @Transactional
  public void deleteModule(UUID id) {
    jdbc.update("delete from module where id = ?", id);
  }

  // ── Pages ───────────────────────────────────────────────────────────────────

  @Override
  @Transactional(readOnly = true)
  public List<Page> pages(UUID moduleId) {
    return jdbc.query("select " + PAGE + " from module_page where module_id = ? order by position, slug",
        JdbcModuleStore::page, moduleId);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Page> page(UUID moduleId, String slug) {
    return jdbc.query("select " + PAGE + " from module_page where module_id = ? and slug = ?",
        JdbcModuleStore::page, moduleId, slug).stream().findFirst();
  }

  @Override
  @Transactional
  public Page insertPage(UUID moduleId, String slug, String title, int position, JsonNode draft) {
    return jdbc.queryForObject("insert into module_page (module_id, slug, title, position, draft) values (?, ?, ?, ?, ?::jsonb) "
        + "returning " + PAGE, JdbcModuleStore::page, moduleId, slug, title, position,
        draft == null ? "{}" : Json.write(draft));
  }

  @Override
  @Transactional
  public Page updatePage(UUID pageId, String title, Integer position, JsonNode draft) {
    return jdbc.queryForObject("""
        update module_page set title = coalesce(?, title), position = coalesce(?, position),
          draft = coalesce(?::jsonb, draft), updated_at = now()
        where id = ? returning\s""" + PAGE, JdbcModuleStore::page, title, position, text(draft), pageId);
  }

  @Override
  @Transactional
  public Page publish(UUID pageId, JsonNode definition, UUID by) {
    Integer next = jdbc.queryForObject("select published_version + 1 from module_page where id = ?", Integer.class, pageId);
    int version = next == null ? 1 : next;
    jdbc.update("insert into module_page_version (page_id, version, definition, published_by) values (?, ?, ?::jsonb, ?)",
        pageId, version, Json.write(definition), by);
    return jdbc.queryForObject("""
        update module_page set published = ?::jsonb, published_version = ?, published_at = now(), updated_at = now()
        where id = ? returning\s""" + PAGE, JdbcModuleStore::page, Json.write(definition), version, pageId);
  }

  @Override
  @Transactional(readOnly = true)
  public List<PageVersion> versions(UUID pageId) {
    return jdbc.query("select id, page_id, version, definition, published_by, published_at from module_page_version "
            + "where page_id = ? order by version desc limit 50",
        (rs, i) -> new PageVersion(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getInt(3),
            json(rs.getString(4)), rs.getObject(5, UUID.class), at(rs.getTimestamp(6))), pageId);
  }

  @Override
  @Transactional
  public void approvePages(UUID moduleId, boolean approve) {
    jdbc.update(approve
        ? "update module_page set approved_version = case when published is null then null else published_version end where module_id = ?"
        : "update module_page set approved_version = null where module_id = ?", moduleId);
  }

  @Override
  @Transactional
  public void deletePage(UUID pageId) {
    jdbc.update("delete from module_page where id = ?", pageId);
  }

  // ── Record types and rows ───────────────────────────────────────────────────

  @Override
  @Transactional(readOnly = true)
  public List<RecordType> recordTypes(UUID userId) {
    return jdbc.query("select " + TYPE + " from record_type where user_id = ? order by name", JdbcModuleStore::type, userId);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<RecordType> recordType(UUID id) {
    return jdbc.query("select " + TYPE + " from record_type where id = ?", JdbcModuleStore::type, id).stream().findFirst();
  }

  @Override
  @Transactional
  public RecordType saveRecordType(UUID id, UUID userId, UUID agentId, String name, String description,
                                   JsonNode fields, JsonNode keyFields, JsonNode tags, String classification,
                                   JsonNode source, boolean storesRows) {
    if (id == null) {
      return jdbc.queryForObject("""
          insert into record_type (user_id, agent_id, name, description, fields, key_fields, tags, classification, source, stores_rows)
          values (?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb, ?, ?::jsonb, ?) returning\s""" + TYPE, JdbcModuleStore::type,
          userId, agentId, name, description, Json.write(fields), Json.write(keyFields), Json.write(tags),
          classification, text(source), storesRows);
    }
    return jdbc.queryForObject("""
        update record_type set agent_id = ?, name = ?, description = ?, fields = ?::jsonb, key_fields = ?::jsonb,
          tags = ?::jsonb, classification = ?, source = ?::jsonb, stores_rows = ?, updated_at = now()
        where id = ? returning\s""" + TYPE, JdbcModuleStore::type, agentId, name, description, Json.write(fields),
        Json.write(keyFields), Json.write(tags), classification, text(source), storesRows, id);
  }

  @Override
  @Transactional
  public void deleteRecordType(UUID id) {
    jdbc.update("delete from record_type where id = ?", id);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Row> rows(UUID recordTypeId, int limit) {
    return jdbc.query("select " + ROW + " from module_record where record_type_id = ? order by created_at desc limit ?",
        JdbcModuleStore::row, recordTypeId, limit);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Row> row(UUID recordTypeId, UUID rowId) {
    return jdbc.query("select " + ROW + " from module_record where record_type_id = ? and id = ?",
        JdbcModuleStore::row, recordTypeId, rowId).stream().findFirst();
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Row> rowByKey(UUID recordTypeId, String keyHash) {
    return jdbc.query("select " + ROW + " from module_record where record_type_id = ? and key_hash = ?",
        JdbcModuleStore::row, recordTypeId, keyHash).stream().findFirst();
  }

  @Override
  @Transactional
  public Row insertRow(UUID recordTypeId, UUID userId, JsonNode data, String keyHash) {
    return jdbc.queryForObject("insert into module_record (record_type_id, user_id, data, key_hash) values (?, ?, ?::jsonb, ?) "
        + "returning " + ROW, JdbcModuleStore::row, recordTypeId, userId, Json.write(data), keyHash);
  }

  @Override
  @Transactional
  public Row updateRow(UUID rowId, JsonNode data, String keyHash) {
    return jdbc.queryForObject("update module_record set data = ?::jsonb, key_hash = ?, updated_at = now() where id = ? "
        + "returning " + ROW, JdbcModuleStore::row, Json.write(data), keyHash, rowId);
  }

  @Override
  @Transactional
  public boolean deleteRow(UUID recordTypeId, UUID rowId) {
    return jdbc.update("delete from module_record where record_type_id = ? and id = ?", recordTypeId, rowId) > 0;
  }

  @Override
  @Transactional(readOnly = true)
  public int countRows(UUID recordTypeId) {
    Integer n = jdbc.queryForObject("select count(*) from module_record where record_type_id = ?", Integer.class, recordTypeId);
    return n == null ? 0 : n;
  }
}
