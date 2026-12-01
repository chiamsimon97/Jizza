package com.jizza.engine.infra.organization;

import com.jizza.engine.api.organization.TemplateCatalog;
import com.jizza.engine.api.util.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@link TemplateCatalog.Store} on {@code org_template_install} and {@code org_blueprint_repeat}. */
@Service
public class JdbcTemplateStore implements TemplateCatalog.Store {

  private static final String REPEAT = """
      id, workspace_id, blueprint_id, title, start_values::text, from_seat_id, schedule::text, next_at, is_on,
      last_posted_at, template_origin, created_by_user_id, created_at, updated_at, version""";

  private final JdbcTemplate jdbc;

  public JdbcTemplateStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  @Transactional
  public TemplateCatalog.Install record(UUID ws, String packKey, int packVersion, String mode, UUID installedBy,
                                        JsonNode report) {
    return jdbc.queryForObject("""
        insert into org_template_install (workspace_id, pack_key, pack_version, mode, installed_by_user_id, report)
        values (?, ?, ?, ?, ?, ?::jsonb)
        returning id, workspace_id, pack_key, pack_version, mode, installed_by_user_id, installed_at, report::text""",
        JdbcTemplateStore::install, ws, packKey, packVersion, mode, installedBy, Json.write(report));
  }

  @Override
  @Transactional(readOnly = true)
  public List<TemplateCatalog.Install> installs(UUID ws) {
    return jdbc.query("""
        select id, workspace_id, pack_key, pack_version, mode, installed_by_user_id, installed_at, report::text
        from org_template_install where workspace_id = ? order by installed_at desc""",
        JdbcTemplateStore::install, ws);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Repeat> repeats(UUID ws, UUID blueprintId) {
    return jdbc.query("select " + REPEAT + " from org_blueprint_repeat where workspace_id = ? and blueprint_id = ?"
        + " order by created_at, id", JdbcTemplateStore::repeat, ws, blueprintId);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Repeat> repeat(UUID ws, UUID id) {
    return jdbc.query("select " + REPEAT + " from org_blueprint_repeat where workspace_id = ? and id = ?",
        JdbcTemplateStore::repeat, ws, id).stream().findFirst();
  }

  @Override
  @Transactional
  public Repeat insertRepeat(UUID ws, UUID blueprintId, String title, JsonNode startValues, UUID fromSeatId,
                             JsonNode schedule, Instant nextAt, boolean on, String templateOrigin, UUID createdBy) {
    return jdbc.queryForObject("""
        insert into org_blueprint_repeat (workspace_id, blueprint_id, title, start_values, from_seat_id, schedule,
          next_at, is_on, template_origin, created_by_user_id)
        values (?, ?, ?, ?::jsonb, ?, ?::jsonb, ?, ?, ?, ?)
        returning\s""" + REPEAT, JdbcTemplateStore::repeat, ws, blueprintId, title, Json.write(startValues),
        fromSeatId, Json.write(schedule), nextAt == null ? null : Timestamp.from(nextAt), on, templateOrigin,
        createdBy);
  }

  @Override
  @Transactional
  public Repeat updateRepeat(UUID ws, UUID id, String title, JsonNode startValues, UUID fromSeatId,
                             JsonNode schedule, Instant nextAt, boolean on) {
    return jdbc.queryForObject("""
        update org_blueprint_repeat set title = ?, start_values = ?::jsonb, from_seat_id = ?, schedule = ?::jsonb,
          next_at = ?, is_on = ?, updated_at = now(), version = version + 1
        where workspace_id = ? and id = ?
        returning\s""" + REPEAT, JdbcTemplateStore::repeat, title, Json.write(startValues), fromSeatId,
        Json.write(schedule), nextAt == null ? null : Timestamp.from(nextAt), on, ws, id);
  }

  @Override
  @Transactional
  public boolean deleteRepeat(UUID ws, UUID id) {
    return jdbc.update("delete from org_blueprint_repeat where workspace_id = ? and id = ?", ws, id) > 0;
  }

  @Override
  @Transactional(readOnly = true)
  public List<Repeat> dueRepeats(UUID onlyWorkspace, Instant now, int limit) {
    return jdbc.query("select " + REPEAT + " from org_blueprint_repeat where is_on and next_at <= ?"
        + " and (?::uuid is null or workspace_id = ?::uuid) order by next_at, id limit ?",
        JdbcTemplateStore::repeat, Timestamp.from(now), onlyWorkspace, onlyWorkspace, limit);
  }

  @Override
  @Transactional
  public void advanceRepeat(UUID ws, UUID id, Instant nextAt, Instant lastPostedAt) {
    jdbc.update("""
        update org_blueprint_repeat set next_at = ?, last_posted_at = coalesce(?, last_posted_at),
          updated_at = now(), version = version + 1
        where workspace_id = ? and id = ?""", nextAt == null ? null : Timestamp.from(nextAt),
        lastPostedAt == null ? null : Timestamp.from(lastPostedAt), ws, id);
  }

  private static TemplateCatalog.Install install(ResultSet rs, int i) throws SQLException {
    return new TemplateCatalog.Install(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
        rs.getInt(4), rs.getString(5), rs.getObject(6, UUID.class), rs.getTimestamp(7).toInstant(),
        Json.read(rs.getString(8)));
  }

  private static Repeat repeat(ResultSet rs, int i) throws SQLException {
    var next = rs.getTimestamp(8);
    var last = rs.getTimestamp(10);
    return new Repeat(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
        rs.getString(4), Json.read(rs.getString(5)), rs.getObject(6, UUID.class), Json.read(rs.getString(7)),
        next == null ? null : next.toInstant(), rs.getBoolean(9), last == null ? null : last.toInstant(),
        rs.getString(11), rs.getObject(12, UUID.class), rs.getTimestamp(13).toInstant(),
        rs.getTimestamp(14).toInstant(), rs.getLong(15));
  }
}
