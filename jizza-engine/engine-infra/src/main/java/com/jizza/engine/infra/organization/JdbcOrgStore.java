package com.jizza.engine.infra.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.organization.OrgRecords;
import com.jizza.engine.api.organization.OrgRecords.GrantScope;
import com.jizza.engine.api.organization.OrgRecords.UnitKind;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.util.Json;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@link OrgStore} on the {@code org_*} tables, in plain SQL. Every statement names the account. */
@Service
public class JdbcOrgStore implements OrgStore {

  private static final String SETTINGS = """
      workspace_id, enabled_at, calendar::text, members_agents_may_read, members_agents_may_remember,
      escalation::text, job_prefix, updated_at, version""";
  private static final String UNIT = """
      id, workspace_id, parent_id, kind, name, head_seat_id, sort, path, status, template_origin, version""";
  private static final String POSITION = """
      id, workspace_id, name, level_id, scope, grants::text, status, template_origin, version""";
  private static final String SEAT = """
      s.id, s.workspace_id, s.unit_id, s.position_id, s.title, s.reports_to_seat_id, s.holder_user_id,
      case when s.holder_user_id is null then null else s.holder_name end,
      s.planned_holder_name, s.planned_holder_email::text, s.sort, s.status,
      exists (select 1 from workspace_invitations i where i.seat_id = s.id and i.status = 'pending'
              and i.expires_at > now()),
      s.version""";

  private final JdbcTemplate jdbc;

  public JdbcOrgStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  @Transactional
  public void lock(UUID ws) {
    jdbc.query("select id from workspaces where id = ? for update", rs -> {}, ws);
  }

  // ── Settings ──────────────────────────────────────────────────────────────

  @Override
  @Transactional(readOnly = true)
  public Optional<OrgRecords.Settings> settings(UUID ws) {
    return jdbc.query("select " + SETTINGS + " from org_settings where workspace_id = ?",
        JdbcOrgStore::settings, ws).stream().findFirst();
  }

  private static final RowMapper<OrgRecords.UnitNote> NOTE = (rs, i) -> new OrgRecords.UnitNote(
      rs.getObject("id", UUID.class), rs.getObject("workspace_id", UUID.class), rs.getObject("unit_id", UUID.class),
      rs.getString("body"), rs.getObject("author_user_id", UUID.class), rs.getString("author_name"),
      rs.getTimestamp("created_at").toInstant());

  @Override
  @Transactional(readOnly = true)
  public List<OrgRecords.UnitNote> unitNotes(UUID ws, UUID unitId) {
    return jdbc.query("select * from org_unit_note where workspace_id = ? and unit_id = ? order by created_at desc, id",
        NOTE, ws, unitId);
  }

  @Override
  @Transactional
  public OrgRecords.UnitNote addUnitNote(UUID ws, UUID unitId, String body, UUID authorUserId, String authorName) {
    return jdbc.queryForObject("insert into org_unit_note (workspace_id, unit_id, body, author_user_id, author_name) "
        + "values (?, ?, ?, ?, ?) returning *", NOTE, ws, unitId, body, authorUserId, authorName);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<OrgRecords.UnitNote> unitNote(UUID ws, UUID noteId) {
    return jdbc.query("select * from org_unit_note where workspace_id = ? and id = ?", NOTE, ws, noteId).stream().findFirst();
  }

  @Override
  @Transactional
  public boolean deleteUnitNote(UUID ws, UUID noteId) {
    return jdbc.update("delete from org_unit_note where workspace_id = ? and id = ?", ws, noteId) > 0;
  }

  @Override
  @Transactional(readOnly = true)
  public int countUnitNotes(UUID ws, UUID unitId) {
    Integer n = jdbc.queryForObject("select count(*) from org_unit_note where workspace_id = ? and unit_id = ?",
        Integer.class, ws, unitId);
    return n == null ? 0 : n;
  }

  @Override
  @Transactional(readOnly = true)
  public List<OrgRecords.Holiday> holidays(UUID ws) {
    return jdbc.query("select id, workspace_id, day, name from org_holiday where workspace_id = ? order by day",
        (rs, i) -> new OrgRecords.Holiday(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
            rs.getDate(3).toLocalDate(), rs.getString(4)), ws);
  }

  @Override
  @Transactional
  public OrgRecords.Holiday saveHoliday(UUID ws, java.time.LocalDate day, String name) {
    return jdbc.queryForObject("""
        insert into org_holiday (workspace_id, day, name) values (?, ?, ?)
        on conflict (workspace_id, day) do update set name = excluded.name
        returning id, workspace_id, day, name""",
        (rs, i) -> new OrgRecords.Holiday(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
            rs.getDate(3).toLocalDate(), rs.getString(4)), ws, java.sql.Date.valueOf(day), name);
  }

  @Override
  @Transactional
  public boolean deleteHoliday(UUID ws, UUID id) {
    return jdbc.update("delete from org_holiday where workspace_id = ? and id = ?", ws, id) > 0;
  }

  @Override
  @Transactional
  public OrgRecords.Settings enable(UUID ws, JsonNode calendar, String jobPrefix) {
    jdbc.update("""
        insert into org_settings (workspace_id, calendar, job_prefix) values (?, ?::jsonb, ?)
        on conflict (workspace_id) do nothing""", ws, Json.write(calendar), jobPrefix);
    return settings(ws).orElseThrow();
  }

  @Override
  @Transactional
  public OrgRecords.Settings updateSettings(UUID ws, JsonNode calendar, boolean read, boolean remember,
                                            JsonNode escalation, String jobPrefix) {
    jdbc.update("""
        update org_settings set calendar = ?::jsonb, members_agents_may_read = ?,
          members_agents_may_remember = ?, escalation = ?::jsonb, job_prefix = ?, updated_at = now(),
          version = version + 1 where workspace_id = ?""",
        Json.write(calendar), read, remember, Json.write(escalation), jobPrefix, ws);
    return settings(ws).orElseThrow();
  }

  // ── Levels ────────────────────────────────────────────────────────────────

  @Override
  @Transactional(readOnly = true)
  public List<OrgRecords.Level> levels(UUID ws) {
    return jdbc.query("select id, workspace_id, rank, name, starting_scope from org_level "
        + "where workspace_id = ? order by rank", JdbcOrgStore::level, ws);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<OrgRecords.Level> level(UUID ws, UUID id) {
    return jdbc.query("select id, workspace_id, rank, name, starting_scope from org_level "
        + "where workspace_id = ? and id = ?", JdbcOrgStore::level, ws, id).stream().findFirst();
  }

  @Override
  @Transactional
  public OrgRecords.Level insertLevel(UUID ws, int rank, String name, GrantScope scope) {
    UUID id = jdbc.queryForObject("""
        insert into org_level (workspace_id, rank, name, starting_scope) values (?, ?, ?, ?)
        returning id""", UUID.class, ws, rank, name, scope.db());
    return level(ws, id).orElseThrow();
  }

  @Override
  @Transactional
  public OrgRecords.Level updateLevel(UUID ws, UUID id, int rank, String name, GrantScope scope) {
    jdbc.update("update org_level set rank = ?, name = ?, starting_scope = ? where workspace_id = ? and id = ?",
        rank, name, scope.db(), ws, id);
    return level(ws, id).orElseThrow();
  }

  @Override
  @Transactional(readOnly = true)
  public int positionsOnLevel(UUID ws, UUID levelId) {
    return jdbc.queryForObject("select count(*) from org_position where workspace_id = ? "
        + "and level_id = ? and status = 'active'", Integer.class, ws, levelId);
  }

  @Override
  @Transactional
  public void deleteLevel(UUID ws, UUID id) {
    jdbc.update("delete from org_level where workspace_id = ? and id = ?", ws, id);
  }

  // ── Units ─────────────────────────────────────────────────────────────────

  @Override
  @Transactional(readOnly = true)
  public List<OrgRecords.Unit> units(UUID ws) {
    return jdbc.query("select " + UNIT + " from org_unit where workspace_id = ? order by path, sort, name",
        JdbcOrgStore::unit, ws);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<OrgRecords.Unit> unit(UUID ws, UUID id) {
    return jdbc.query("select " + UNIT + " from org_unit where workspace_id = ? and id = ?",
        JdbcOrgStore::unit, ws, id).stream().findFirst();
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<OrgRecords.Unit> root(UUID ws) {
    return jdbc.query("select " + UNIT + " from org_unit where workspace_id = ? and parent_id is null",
        JdbcOrgStore::unit, ws).stream().findFirst();
  }

  @Override
  @Transactional
  public OrgRecords.Unit insertUnit(UUID ws, UUID parentId, UnitKind kind, String name, int sort,
                                    String templateOrigin) {
    UUID id = UUID.randomUUID();
    String parentPath = parentId == null ? "/" : jdbc.queryForObject(
        "select path from org_unit where workspace_id = ? and id = ?", String.class, ws, parentId);
    jdbc.update("""
        insert into org_unit (id, workspace_id, parent_id, kind, name, sort, path, template_origin)
        values (?, ?, ?, ?, ?, ?, ?, ?)""", id, ws, parentId, kind.db(), name, sort,
        parentPath + id + "/", templateOrigin);
    return unit(ws, id).orElseThrow();
  }

  @Override
  @Transactional
  public OrgRecords.Unit updateUnit(UUID ws, UUID id, UnitKind kind, String name, int sort,
                                    UUID headSeatId) {
    jdbc.update("""
        update org_unit set kind = ?, name = ?, sort = ?, head_seat_id = ?, updated_at = now(),
          version = version + 1 where workspace_id = ? and id = ?""",
        kind.db(), name, sort, headSeatId, ws, id);
    return unit(ws, id).orElseThrow();
  }

  @Override
  @Transactional
  public OrgRecords.Unit moveUnit(UUID ws, UUID id, UUID newParentId, int sort) {
    String oldPath = jdbc.queryForObject("select path from org_unit where workspace_id = ? and id = ?",
        String.class, ws, id);
    String parentPath = jdbc.queryForObject("select path from org_unit where workspace_id = ? and id = ?",
        String.class, ws, newParentId);
    String newPath = parentPath + id + "/";
    jdbc.update("""
        update org_unit set path = ? || substring(path from ?), updated_at = now()
         where workspace_id = ? and path like ? || '%'""",
        newPath, oldPath.length() + 1, ws, oldPath);
    jdbc.update("""
        update org_unit set parent_id = ?, sort = ?, version = version + 1 where workspace_id = ? and id = ?""",
        newParentId, sort, ws, id);
    return unit(ws, id).orElseThrow();
  }

  @Override
  @Transactional
  public void archiveUnit(UUID ws, UUID id) {
    jdbc.update("update org_unit set status = 'archived', head_seat_id = null, updated_at = now(), "
        + "version = version + 1 where workspace_id = ? and id = ?", ws, id);
  }

  @Override
  @Transactional(readOnly = true)
  public int activeChildren(UUID ws, UUID unitId) {
    return jdbc.queryForObject("select count(*) from org_unit where workspace_id = ? and parent_id = ? "
        + "and status = 'active'", Integer.class, ws, unitId);
  }

  @Override
  @Transactional(readOnly = true)
  public int activeSeats(UUID ws, UUID unitId) {
    return jdbc.queryForObject("select count(*) from org_seat where workspace_id = ? and unit_id = ? "
        + "and status = 'active'", Integer.class, ws, unitId);
  }

  // ── Positions ─────────────────────────────────────────────────────────────

  @Override
  @Transactional(readOnly = true)
  public List<OrgRecords.Position> positions(UUID ws) {
    return jdbc.query("select " + POSITION + " from org_position where workspace_id = ? and status = 'active' "
        + "order by name", JdbcOrgStore::position, ws);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<OrgRecords.Position> position(UUID ws, UUID id) {
    return jdbc.query("select " + POSITION + " from org_position where workspace_id = ? and id = ?",
        JdbcOrgStore::position, ws, id).stream().findFirst();
  }

  @Override
  @Transactional
  public OrgRecords.Position insertPosition(UUID ws, String name, UUID levelId, GrantScope scope,
                                            JsonNode grants, String templateOrigin) {
    UUID id = jdbc.queryForObject("""
        insert into org_position (workspace_id, name, level_id, scope, grants, template_origin)
        values (?, ?, ?, ?, ?::jsonb, ?) returning id""", UUID.class, ws, name, levelId, scope.db(),
        Json.write(grants), templateOrigin);
    return position(ws, id).orElseThrow();
  }

  @Override
  @Transactional
  public OrgRecords.Position updatePosition(UUID ws, UUID id, String name, UUID levelId,
                                            GrantScope scope, JsonNode grants) {
    jdbc.update("""
        update org_position set name = ?, level_id = ?, scope = ?, grants = ?::jsonb,
          version = version + 1 where workspace_id = ? and id = ?""",
        name, levelId, scope.db(), Json.write(grants), ws, id);
    return position(ws, id).orElseThrow();
  }

  @Override
  @Transactional(readOnly = true)
  public int seatsOnPosition(UUID ws, UUID positionId) {
    return jdbc.queryForObject("select count(*) from org_seat where workspace_id = ? and position_id = ? "
        + "and status = 'active'", Integer.class, ws, positionId);
  }

  @Override
  @Transactional
  public void archivePosition(UUID ws, UUID id) {
    jdbc.update("update org_position set status = 'archived', version = version + 1 "
        + "where workspace_id = ? and id = ?", ws, id);
  }

  // ── Seats ─────────────────────────────────────────────────────────────────

  @Override
  @Transactional(readOnly = true)
  public List<OrgRecords.Seat> seats(UUID ws) {
    return jdbc.query("select " + SEAT + " from org_seat s where s.workspace_id = ? and s.status = 'active' "
        + "order by s.unit_id, s.sort, s.title", JdbcOrgStore::seat, ws);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<OrgRecords.Seat> seat(UUID ws, UUID id) {
    return jdbc.query("select " + SEAT + " from org_seat s where s.workspace_id = ? and s.id = ?",
        JdbcOrgStore::seat, ws, id).stream().findFirst();
  }

  @Override
  @Transactional(readOnly = true)
  public List<OrgRecords.Seat> seatsHeldBy(UUID ws, UUID userId) {
    return jdbc.query("select " + SEAT + " from org_seat s where s.workspace_id = ? and s.holder_user_id = ? "
        + "and s.status = 'active' order by s.sort", JdbcOrgStore::seat, ws, userId);
  }

  @Override
  @Transactional
  public OrgRecords.Seat insertSeat(UUID ws, UUID unitId, UUID positionId, String title,
                                    UUID reportsTo, String plannedName, String plannedEmail, int sort,
                                    String templateOrigin) {
    UUID id = jdbc.queryForObject("""
        insert into org_seat (workspace_id, unit_id, position_id, title, reports_to_seat_id,
          planned_holder_name, planned_holder_email, sort, template_origin)
        values (?, ?, ?, ?, ?, ?, ?, ?, ?) returning id""", UUID.class, ws, unitId, positionId, title,
        reportsTo, plannedName, plannedEmail, sort, templateOrigin);
    return seat(ws, id).orElseThrow();
  }

  @Override
  @Transactional
  public OrgRecords.Seat updateSeat(UUID ws, UUID id, UUID unitId, UUID positionId, String title,
                                    UUID reportsTo, String plannedName, String plannedEmail, int sort) {
    jdbc.update("""
        update org_seat set unit_id = ?, position_id = ?, title = ?, reports_to_seat_id = ?,
          planned_holder_name = ?, planned_holder_email = ?, sort = ?, version = version + 1
         where workspace_id = ? and id = ?""",
        unitId, positionId, title, reportsTo, plannedName, plannedEmail, sort, ws, id);
    return seat(ws, id).orElseThrow();
  }

  @Override
  @Transactional
  public OrgRecords.Seat setHolder(UUID ws, UUID seatId, UUID userId, String holderName) {
    jdbc.update("""
        update org_seat set holder_user_id = ?, holder_name = ?, version = version + 1
         where workspace_id = ? and id = ?""", userId, userId == null ? null : holderName, ws, seatId);
    return seat(ws, seatId).orElseThrow();
  }

  @Override
  @Transactional
  public void archiveSeat(UUID ws, UUID id) {
    jdbc.update("update org_seat set status = 'archived', holder_user_id = null, holder_name = null, "
        + "version = version + 1 where workspace_id = ? and id = ?", ws, id);
  }

  @Override
  @Transactional
  public void clearHeadSeat(UUID ws, UUID seatId) {
    jdbc.update("update org_unit set head_seat_id = null, version = version + 1 "
        + "where workspace_id = ? and head_seat_id = ?", ws, seatId);
    jdbc.update("update org_seat set reports_to_seat_id = null where workspace_id = ? "
        + "and reports_to_seat_id = ?", ws, seatId);
  }

  // ── Member profiles ───────────────────────────────────────────────────────

  @Override
  @Transactional(readOnly = true)
  public Optional<OrgRecords.Profile> profile(UUID ws, UUID userId) {
    return jdbc.query("select workspace_id, user_id, display_name, display_title, away_from, away_to, "
        + "stand_in_user_id from org_member_profile where workspace_id = ? and user_id = ?",
        JdbcOrgStore::profile, ws, userId).stream().findFirst();
  }

  @Override
  @Transactional(readOnly = true)
  public List<OrgRecords.Profile> profiles(UUID ws) {
    return jdbc.query("select workspace_id, user_id, display_name, display_title, away_from, away_to, "
        + "stand_in_user_id from org_member_profile where workspace_id = ? order by display_name",
        JdbcOrgStore::profile, ws);
  }

  @Override
  @Transactional
  public void saveProfile(UUID ws, UUID userId, String displayName, String displayTitle) {
    jdbc.update("""
        insert into org_member_profile (workspace_id, user_id, display_name, display_title)
        values (?, ?, ?, ?)
        on conflict (workspace_id, user_id) do update set display_name = excluded.display_name,
          display_title = coalesce(excluded.display_title, org_member_profile.display_title)""",
        ws, userId, displayName, displayTitle);
  }

  @Override
  @Transactional
  public void deleteProfile(UUID ws, UUID userId) {
    jdbc.update("delete from org_member_profile where workspace_id = ? and user_id = ?", ws, userId);
  }

  @Override
  @Transactional
  public void saveAway(UUID ws, UUID userId, LocalDate from, LocalDate to, UUID standInUserId) {
    jdbc.update("update org_member_profile set away_from = ?, away_to = ?, stand_in_user_id = ? "
        + "where workspace_id = ? and user_id = ?", from, to, standInUserId, ws, userId);
  }

  @Override
  @Transactional
  public void saveAwayMove(UUID ws, UUID userId, boolean move, boolean moved) {
    jdbc.update("update org_member_profile set away_move = ?, away_moved = ? where workspace_id = ? and user_id = ?", move, moved, ws, userId);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<OrgRecords.AwayFlags> awayFlags(UUID ws, UUID userId) {
    return jdbc.query("select away_move, away_moved from org_member_profile where workspace_id = ? and user_id = ?",
        (rs, i) -> new OrgRecords.AwayFlags(rs.getBoolean(1), rs.getBoolean(2)), ws, userId).stream().findFirst();
  }

  @Override
  @Transactional(readOnly = true)
  public List<OrgRecords.Profile> awayProfiles(UUID ws) {
    String sql = "select workspace_id, user_id, display_name, display_title, away_from, away_to, stand_in_user_id "
        + "from org_member_profile where away_from is not null";
    return ws == null ? jdbc.query(sql, JdbcOrgStore::profile) : jdbc.query(sql + " and workspace_id = ?", JdbcOrgStore::profile, ws);
  }

  // ── Seat invitations ──────────────────────────────────────────────────────

  @Override
  @Transactional
  public void linkInvitation(UUID invitationId, UUID seatId) {
    jdbc.update("update workspace_invitations set seat_id = ? where id = ?", seatId, invitationId);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<UUID> seatOfInvitation(UUID invitationId) {
    return jdbc.query("select seat_id from workspace_invitations where id = ? and seat_id is not null",
        (rs, i) -> rs.getObject(1, UUID.class), invitationId).stream().findFirst();
  }

  // ── Change log ────────────────────────────────────────────────────────────

  @Override
  @Transactional
  public void log(UUID ws, UUID actorUserId, String actorName, String kind, String target,
                  JsonNode before, JsonNode after) {
    jdbc.update("""
        insert into org_change_log (workspace_id, actor_user_id, actor_name, kind, target, before, after)
        values (?, ?, ?, ?, ?, ?::jsonb, ?::jsonb)""", ws, actorUserId, actorName, kind, target,
        before == null ? null : Json.write(before), after == null ? null : Json.write(after));
  }

  @Override
  @Transactional(readOnly = true)
  public List<OrgRecords.Change> changes(UUID ws, int limit) {
    return jdbc.query("""
        select id, workspace_id, at, actor_user_id, actor_name, kind, target, before::text, after::text
          from org_change_log where workspace_id = ? order by at desc, id limit ?""",
        (rs, i) -> new OrgRecords.Change(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
            rs.getTimestamp(3).toInstant(), rs.getObject(4, UUID.class), rs.getString(5),
            rs.getString(6), rs.getString(7), Json.read(rs.getString(8)), Json.read(rs.getString(9))),
        ws, limit);
  }

  // ── Account facts ─────────────────────────────────────────────────────────

  @Override
  @Transactional(readOnly = true)
  public List<String> sharedAccountsWithOthers(UUID ownerUserId) {
    return jdbc.queryForList("""
        select w.name from workspaces w
         where w.created_by_user_id = ? and w.type <> 'personal'
           and exists (select 1 from workspace_members m where m.workspace_id = w.id and m.user_id <> ?)
         order by w.name""", String.class, ownerUserId, ownerUserId);
  }

  // ── Row mappers ───────────────────────────────────────────────────────────

  private static OrgRecords.Settings settings(ResultSet rs, int i) throws SQLException {
    return new OrgRecords.Settings(rs.getObject(1, UUID.class), rs.getTimestamp(2).toInstant(),
        Json.read(rs.getString(3)), rs.getBoolean(4), rs.getBoolean(5), Json.read(rs.getString(6)),
        rs.getString(7), rs.getTimestamp(8).toInstant(), rs.getLong(9));
  }

  private static OrgRecords.Level level(ResultSet rs, int i) throws SQLException {
    return new OrgRecords.Level(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getInt(3),
        rs.getString(4), GrantScope.of(rs.getString(5)));
  }

  private static OrgRecords.Unit unit(ResultSet rs, int i) throws SQLException {
    return new OrgRecords.Unit(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
        rs.getObject(3, UUID.class), UnitKind.of(rs.getString(4)), rs.getString(5),
        rs.getObject(6, UUID.class), rs.getInt(7), rs.getString(8), rs.getString(9), rs.getString(10),
        rs.getLong(11));
  }

  private static OrgRecords.Position position(ResultSet rs, int i) throws SQLException {
    return new OrgRecords.Position(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
        rs.getString(3), rs.getObject(4, UUID.class), GrantScope.of(rs.getString(5)),
        Json.read(rs.getString(6)), rs.getString(7), rs.getString(8), rs.getLong(9));
  }

  private static OrgRecords.Seat seat(ResultSet rs, int i) throws SQLException {
    return new OrgRecords.Seat(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
        rs.getObject(3, UUID.class), rs.getObject(4, UUID.class), rs.getString(5),
        rs.getObject(6, UUID.class), rs.getObject(7, UUID.class), rs.getString(8), rs.getString(9),
        rs.getString(10), rs.getInt(11), rs.getString(12), rs.getBoolean(13), rs.getLong(14));
  }

  private static OrgRecords.Profile profile(ResultSet rs, int i) throws SQLException {
    var from = rs.getDate(5);
    var to = rs.getDate(6);
    return new OrgRecords.Profile(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
        rs.getString(3), rs.getString(4), from == null ? null : from.toLocalDate(),
        to == null ? null : to.toLocalDate(), rs.getObject(7, UUID.class));
  }
}
