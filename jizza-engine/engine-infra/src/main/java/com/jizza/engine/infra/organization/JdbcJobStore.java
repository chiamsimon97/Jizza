package com.jizza.engine.infra.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.blueprint.JobStore;
import com.jizza.engine.api.util.Json;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@link JobStore} on the {@code org_job*} and {@code org_stage_run} tables, in plain SQL. */
@Service
public class JdbcJobStore implements JobStore {

  private static final String JOB = """
      id, workspace_id, number_text, blueprint_id, blueprint_version, parent_job_id, parent_stage_run_id, title, brief,
      priority, wanted_by, confidential, status, start_values::text, record::text, tokens::text, rework_count,
      posted_by_user_id, posted_by_name, posted_from_seat_id, closed_reason, closed_note, duplicate_of_job_id,
      created_at, closed_at, version""";
  private static final String RUN = """
      id, workspace_id, job_id, node_id, node_kind, node_label, attempt, unit_id, seat_id, assignee_user_id,
      assignee_name, acting_for_user_id, status, queue::text, entered_at, started_at, due_at, done_at, returns::text,
      returns_draft, checklist::text, handover_note, child_job_id, intended_seat_id""";

  private final JdbcTemplate jdbc;
  private final NamedParameterJdbcTemplate named;

  public JdbcJobStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
    this.named = new NamedParameterJdbcTemplate(jdbc);
  }

  // ── Jobs ──────────────────────────────────────────────────────────────────

  @Override
  @Transactional
  public String nextNumber(UUID ws, String prefix) {
    Integer n = jdbc.queryForObject("""
        insert into org_job_counter (workspace_id, prefix, next_number) values (?, ?, 2)
        on conflict (workspace_id, prefix) do update set next_number = org_job_counter.next_number + 1
        returning next_number - 1""", Integer.class, ws, prefix);
    return prefix + "-" + n;
  }

  @Override
  @Transactional
  public Job insertJob(UUID ws, String numberText, UUID blueprintId, int blueprintVersion, UUID parentJobId,
                       UUID parentStageRunId, String title, String brief, String priority, LocalDate wantedBy,
                       boolean confidential, JsonNode startValues, JsonNode tokens, UUID postedByUserId,
                       String postedByName, UUID postedFromSeatId) {
    UUID id = jdbc.queryForObject("""
        insert into org_job (workspace_id, number_text, blueprint_id, blueprint_version, parent_job_id,
          parent_stage_run_id, title, brief, priority, wanted_by, confidential, start_values, tokens,
          posted_by_user_id, posted_by_name, posted_from_seat_id)
        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, ?, ?) returning id""", UUID.class, ws,
        numberText, blueprintId, blueprintVersion, parentJobId, parentStageRunId, title, brief, priority,
        wantedBy == null ? null : java.sql.Date.valueOf(wantedBy), confidential, Json.write(startValues),
        Json.write(tokens), postedByUserId, postedByName, postedFromSeatId);
    return job(ws, id).orElseThrow();
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Job> job(UUID ws, UUID id) {
    return jdbc.query("select " + JOB + " from org_job where workspace_id = ? and id = ?", JdbcJobStore::job, ws, id)
        .stream().findFirst();
  }

  @Override
  @Transactional
  public Optional<Job> lockJob(UUID ws, UUID id) {
    return jdbc.query("select " + JOB + " from org_job where workspace_id = ? and id = ? for update", JdbcJobStore::job,
        ws, id).stream().findFirst();
  }

  @Override
  @Transactional
  public Job saveState(UUID ws, UUID id, JsonNode record, JsonNode tokens, int reworkCount) {
    jdbc.update("update org_job set record = ?::jsonb, tokens = ?::jsonb, rework_count = ?, updated_at = now(), "
        + "version = version + 1 where workspace_id = ? and id = ?", Json.write(record), Json.write(tokens),
        reworkCount, ws, id);
    return job(ws, id).orElseThrow();
  }

  @Override
  @Transactional
  public Job saveStartValues(UUID ws, UUID id, String title, String brief, JsonNode startValues) {
    jdbc.update("update org_job set title = ?, brief = ?, start_values = ?::jsonb, updated_at = now(), "
        + "version = version + 1 where workspace_id = ? and id = ?", title, brief, Json.write(startValues), ws, id);
    return job(ws, id).orElseThrow();
  }

  @Override
  @Transactional
  public Job update(UUID ws, UUID id, String priority, LocalDate wantedBy) {
    jdbc.update("update org_job set priority = ?, wanted_by = ?, updated_at = now(), version = version + 1 "
        + "where workspace_id = ? and id = ?", priority, wantedBy == null ? null : java.sql.Date.valueOf(wantedBy), ws, id);
    return job(ws, id).orElseThrow();
  }

  @Override
  @Transactional
  public Job close(UUID ws, UUID id, String status, String reason, String note, UUID duplicateOf) {
    jdbc.update("update org_job set status = ?, closed_reason = ?, closed_note = ?, duplicate_of_job_id = ?, "
        + "closed_at = now(), updated_at = now(), version = version + 1 where workspace_id = ? and id = ?",
        status, reason, note, duplicateOf, ws, id);
    return job(ws, id).orElseThrow();
  }

  @Override
  @Transactional(readOnly = true)
  public List<Job> list(UUID ws, String visibleSql, Map<String, Object> params, Filter f) {
    StringBuilder sql = new StringBuilder("select " + aliased("j", JOB) + " from org_job j where ").append(visibleSql);
    MapSqlParameterSource p = new MapSqlParameterSource(new HashMap<>(params));
    p.addValue("limit", Math.min(Math.max(f.limit(), 1), 200));
    p.addValue("offset", Math.max(f.offset(), 0));
    if (f.status() != null && !f.status().equals("all")) {
      sql.append(" and j.status = :status");
      p.addValue("status", f.status());
    }
    if (f.blueprintId() != null) {
      sql.append(" and j.blueprint_id = :blueprint");
      p.addValue("blueprint", f.blueprintId());
    }
    if (f.mine()) {
      sql.append(" and (j.posted_by_user_id = :me or exists (select 1 from org_stage_run mr where mr.job_id = j.id "
          + "and mr.assignee_user_id = :me and mr.status in ('waiting', 'active')))");
      p.addValue("me", f.me());
    }
    if (f.query() != null && !f.query().isBlank()) {
      sql.append(" and (j.title ilike :q or j.number_text ilike :q)");
      p.addValue("q", "%" + f.query().trim().replace("%", "").replace("_", "") + "%");
    }
    sql.append(" order by j.created_at desc, j.id limit :limit offset :offset");
    return named.query(sql.toString(), p, JdbcJobStore::job);
  }

  @Override
  @Transactional(readOnly = true)
  public List<PanelRun> openStageRuns(UUID ws, String visibleSql, Map<String, Object> params, int limit) {
    MapSqlParameterSource p = new MapSqlParameterSource(new HashMap<>(params));
    p.addValue("limit", Math.min(Math.max(limit, 1), 5000));
    String sql = "select j.id as job_id, j.number_text, j.title, j.priority, j.confidential, j.rework_count, j.blueprint_id, "
        + "j.blueprint_version, r.id as run_id, r.node_id, r.node_label, r.node_kind, r.status, r.attempt, r.assignee_name, "
        + "(r.acting_for_user_id is not null) as acting_for, r.entered_at, r.due_at "
        + "from org_job j join org_stage_run r on r.job_id = j.id where " + visibleSql
        + " and j.status = 'open' and r.status in ('waiting', 'queued', 'active') order by j.created_at desc, j.id, r.entered_at limit :limit";
    return named.query(sql, p, (rs, i) -> new PanelRun(rs.getObject("job_id", UUID.class), rs.getString("number_text"),
        rs.getString("title"), rs.getString("priority"), rs.getBoolean("confidential"), rs.getInt("rework_count"),
        rs.getObject("blueprint_id", UUID.class), rs.getInt("blueprint_version"), rs.getObject("run_id", UUID.class),
        rs.getString("node_id"), rs.getString("node_label"), rs.getString("node_kind"), rs.getString("status"),
        rs.getInt("attempt"), rs.getString("assignee_name"), rs.getBoolean("acting_for"),
        rs.getTimestamp("entered_at").toInstant(), rs.getTimestamp("due_at") == null ? null : rs.getTimestamp("due_at").toInstant()));
  }

  @Override
  @Transactional(readOnly = true)
  public List<InsightRun> insightRuns(UUID ws, String scopeSql, Map<String, Object> params, java.time.Instant since, int limit) {
    MapSqlParameterSource p = new MapSqlParameterSource(new HashMap<>(params));
    p.addValue("since", java.sql.Timestamp.from(since));
    p.addValue("limit", Math.min(Math.max(limit, 1), 50_000));
    String sql = "select j.blueprint_id, r.node_id, r.node_label, r.status, r.attempt, r.entered_at, r.due_at, r.done_at "
        + "from org_stage_run r join org_job j on j.id = r.job_id where " + scopeSql
        + " and r.status not in ('skipped', 'cancelled') and (r.entered_at >= :since or r.status in ('waiting', 'queued', 'active')) "
        + "order by r.entered_at desc limit :limit";
    return named.query(sql, p, (rs, i) -> new InsightRun(rs.getObject("blueprint_id", UUID.class), rs.getString("node_id"),
        rs.getString("node_label"), rs.getString("status"), rs.getInt("attempt"), rs.getTimestamp("entered_at").toInstant(),
        rs.getTimestamp("due_at") == null ? null : rs.getTimestamp("due_at").toInstant(),
        rs.getTimestamp("done_at") == null ? null : rs.getTimestamp("done_at").toInstant()));
  }

  @Override
  @Transactional(readOnly = true)
  public List<Job> children(UUID ws, UUID parentJobId) {
    return jdbc.query("select " + JOB + " from org_job where workspace_id = ? and parent_job_id = ? order by created_at",
        JdbcJobStore::job, ws, parentJobId);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Job> openChildOfRun(UUID ws, UUID parentStageRunId) {
    return jdbc.query("select " + JOB + " from org_job where workspace_id = ? and parent_stage_run_id = ? and status = 'open' "
        + "order by created_at desc limit 1", JdbcJobStore::job, ws, parentStageRunId).stream().findFirst();
  }

  @Override
  @Transactional(readOnly = true)
  public boolean hasOpenJobNotReached(UUID ws, UUID blueprintId, int version, String nodeId) {
    Boolean found = jdbc.queryForObject("select exists(select 1 from org_job j where j.workspace_id = ? and j.blueprint_id = ? "
        + "and j.blueprint_version = ? and j.status = 'open' and not exists "
        + "(select 1 from org_stage_run r where r.job_id = j.id and r.node_id = ?))", Boolean.class, ws, blueprintId, version, nodeId);
    return Boolean.TRUE.equals(found);
  }

  @Override
  @Transactional(readOnly = true)
  public java.util.Map<Integer, Integer> openJobCountsByVersion(UUID ws, UUID blueprintId) {
    java.util.Map<Integer, Integer> out = new java.util.HashMap<>();
    jdbc.query("select blueprint_version, count(*) as n from org_job where workspace_id = ? and blueprint_id = ? "
        + "and status = 'open' group by blueprint_version", rs -> {
          out.put(rs.getInt("blueprint_version"), rs.getInt("n"));
        }, ws, blueprintId);
    return out;
  }

  // ── Stage runs ────────────────────────────────────────────────────────────

  @Override
  @Transactional(readOnly = true)
  public List<Run> runs(UUID ws, UUID jobId) {
    return jdbc.query("select " + RUN + " from org_stage_run where workspace_id = ? and job_id = ? "
        + "order by entered_at, attempt, id", JdbcJobStore::run, ws, jobId);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Run> runsOf(UUID ws, Set<UUID> jobIds) {
    if (jobIds.isEmpty()) return List.of();
    return named.query("select " + RUN + " from org_stage_run where workspace_id = :ws and job_id in (:ids) "
        + "order by entered_at, attempt, id", new MapSqlParameterSource("ws", ws).addValue("ids", jobIds),
        JdbcJobStore::run);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Run> run(UUID ws, UUID runId) {
    return jdbc.query("select " + RUN + " from org_stage_run where workspace_id = ? and id = ?", JdbcJobStore::run, ws, runId)
        .stream().findFirst();
  }

  @Override
  @Transactional
  public Run insertRun(UUID ws, UUID jobId, String nodeId, String nodeKind, String nodeLabel, int attempt, UUID unitId,
                       UUID seatId, UUID assigneeUserId, String assigneeName, UUID actingForUserId, String status,
                       JsonNode queue, JsonNode checklist) {
    UUID id = jdbc.queryForObject("""
        insert into org_stage_run (workspace_id, job_id, node_id, node_kind, node_label, attempt, unit_id, seat_id,
          assignee_user_id, assignee_name, acting_for_user_id, status, queue, checklist)
        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb) returning id""", UUID.class, ws, jobId, nodeId,
        nodeKind, nodeLabel, attempt, unitId, seatId, assigneeUserId, assigneeName, actingForUserId, status,
        queue == null ? null : Json.write(queue), Json.write(checklist == null ? Json.mapper().createArrayNode() : checklist));
    return run(ws, id).orElseThrow();
  }

  @Override
  @Transactional
  public Run assign(UUID ws, UUID runId, UUID seatId, UUID assigneeUserId, String assigneeName, UUID actingForUserId,
                    String status) {
    jdbc.update("update org_stage_run set seat_id = ?, assignee_user_id = ?, assignee_name = ?, acting_for_user_id = ?, "
        + "status = ?, version = version + 1 where workspace_id = ? and id = ?", seatId, assigneeUserId, assigneeName,
        actingForUserId, status, ws, runId);
    return run(ws, runId).orElseThrow();
  }

  @Override
  @Transactional
  public Run start(UUID ws, UUID runId) {
    jdbc.update("update org_stage_run set status = 'active', started_at = coalesce(started_at, now()), "
        + "version = version + 1 where workspace_id = ? and id = ?", ws, runId);
    return run(ws, runId).orElseThrow();
  }

  @Override
  @Transactional
  public Run saveReturns(UUID ws, UUID runId, JsonNode returns, boolean draft) {
    jdbc.update("update org_stage_run set returns = ?::jsonb, returns_draft = ?, version = version + 1 "
        + "where workspace_id = ? and id = ?", Json.write(returns), draft, ws, runId);
    return run(ws, runId).orElseThrow();
  }

  @Override
  @Transactional
  public Run finish(UUID ws, UUID runId, String status, JsonNode returns) {
    jdbc.update("update org_stage_run set status = ?, returns = coalesce(?::jsonb, returns), returns_draft = false, "
        + "done_at = now(), version = version + 1 where workspace_id = ? and id = ?", status,
        returns == null ? null : Json.write(returns), ws, runId);
    return run(ws, runId).orElseThrow();
  }

  @Override
  @Transactional
  public Run setDue(UUID ws, UUID runId, Instant dueAt) {
    jdbc.update("update org_stage_run set due_at = ?, version = version + 1 where workspace_id = ? and id = ?",
        dueAt == null ? null : Timestamp.from(dueAt), ws, runId);
    return run(ws, runId).orElseThrow();
  }

  @Override
  @Transactional
  public Run move(UUID ws, UUID runId, UUID seatId, UUID assigneeUserId, String assigneeName, UUID actingForUserId,
                  UUID intendedSeatId, String status, String handoverNote) {
    jdbc.update("update org_stage_run set seat_id = ?, assignee_user_id = ?, assignee_name = ?, acting_for_user_id = ?, "
        + "intended_seat_id = ?, status = ?, started_at = null, queue = case when ? = 'queued' then queue else queue end, "
        + "handover_note = coalesce(?, handover_note), version = version + 1 where workspace_id = ? and id = ?",
        seatId, assigneeUserId, assigneeName, actingForUserId, intendedSeatId, status, status, handoverNote, ws, runId);
    return run(ws, runId).orElseThrow();
  }

  @Override
  @Transactional
  public void clearActingFor(UUID ws, UUID runId) {
    jdbc.update("update org_stage_run set acting_for_user_id = null, version = version + 1 where workspace_id = ? and id = ?", ws, runId);
  }

  @Override
  @Transactional
  public void setIntendedSeat(UUID ws, UUID runId, UUID seatId) {
    jdbc.update("update org_stage_run set intended_seat_id = ? where workspace_id = ? and id = ?", seatId, ws, runId);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Run> openRunsOf(UUID ws, UUID userId) {
    return jdbc.query("select " + RUN + " from org_stage_run where workspace_id = ? and assignee_user_id = ? "
        + "and status in ('waiting', 'active') order by entered_at, id", JdbcJobStore::run, ws, userId);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Run> openRunsActingFor(UUID ws, UUID userId) {
    return jdbc.query("select " + RUN + " from org_stage_run where workspace_id = ? and acting_for_user_id = ? "
        + "and status in ('waiting', 'active') order by entered_at, id", JdbcJobStore::run, ws, userId);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Run> openRunsOfSeat(UUID ws, UUID seatId) {
    return jdbc.query("select " + RUN + " from org_stage_run where workspace_id = ? and (seat_id = ? or intended_seat_id = ?) "
        + "and status in ('waiting', 'active') order by entered_at, id", JdbcJobStore::run, ws, seatId, seatId);
  }

  @Override
  @Transactional
  public void setClock(UUID ws, UUID runId, Instant dueAt, Instant nextNoticeAt) {
    jdbc.update("update org_stage_run set due_at = ?, next_notice_at = ?, version = version + 1 where workspace_id = ? and id = ?",
        dueAt == null ? null : Timestamp.from(dueAt), nextNoticeAt == null ? null : Timestamp.from(nextNoticeAt), ws, runId);
  }

  @Override
  @Transactional
  public void noticeSent(UUID ws, UUID runId, String notice, Instant nextNoticeAt) {
    jdbc.update("update org_stage_run set notices_sent = array_append(notices_sent, ?), next_notice_at = ?, version = version + 1 "
        + "where workspace_id = ? and id = ? and not (? = any(notices_sent))",
        notice, nextNoticeAt == null ? null : Timestamp.from(nextNoticeAt), ws, runId, notice);
  }

  @Override
  @Transactional(readOnly = true)
  public Set<String> noticesSent(UUID ws, UUID runId) {
    Set<String> out = new java.util.HashSet<>();
    jdbc.query("select unnest(notices_sent) from org_stage_run where workspace_id = ? and id = ?",
        rs -> {
          out.add(rs.getString(1));
        }, ws, runId);
    return out;
  }

  @Override
  @Transactional(readOnly = true)
  public List<Run> dueForNotice(Instant now, int limit) {
    return jdbc.query("select " + RUN + " from org_stage_run where next_notice_at <= ? "
        + "and status in ('waiting', 'active', 'queued') order by next_notice_at limit ?",
        JdbcJobStore::run, Timestamp.from(now), limit);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Run> dueForNotice(UUID ws, Instant now, int limit) {
    return jdbc.query("select " + RUN + " from org_stage_run where workspace_id = ? and next_notice_at <= ? "
        + "and status in ('waiting', 'active', 'queued') order by next_notice_at limit ?",
        JdbcJobStore::run, ws, Timestamp.from(now), limit);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Run> openRuns(UUID ws) {
    return jdbc.query("select " + RUN + " from org_stage_run where workspace_id = ? and status in ('waiting', 'active', 'queued')",
        JdbcJobStore::run, ws);
  }

  @Override
  @Transactional(readOnly = true)
  public Map<String, Integer> attempts(UUID ws, UUID jobId) {
    Map<String, Integer> out = new HashMap<>();
    jdbc.query("select node_id, max(attempt) from org_stage_run where workspace_id = ? and job_id = ? group by node_id",
        rs -> {
          out.put(rs.getString(1), rs.getInt(2));
        }, ws, jobId);
    return out;
  }

  @Override
  @Transactional(readOnly = true)
  public Set<UUID> holdersOf(UUID ws, UUID jobId, Set<String> nodeIds) {
    if (nodeIds.isEmpty()) return Set.of();
    Set<UUID> out = new HashSet<>();
    named.query("select distinct assignee_user_id from org_stage_run where workspace_id = :ws and job_id = :job "
        + "and node_id in (:nodes) and assignee_user_id is not null",
        new MapSqlParameterSource("ws", ws).addValue("job", jobId).addValue("nodes", nodeIds),
        rs -> {
          out.add(rs.getObject(1, UUID.class));
        });
    return out;
  }

  @Override
  @Transactional(readOnly = true)
  public Map<UUID, Integer> openStageCounts(UUID ws) {
    Map<UUID, Integer> out = new HashMap<>();
    jdbc.query("select assignee_user_id, count(*) from org_stage_run where workspace_id = ? "
        + "and status in ('waiting', 'active') and assignee_user_id is not null "
        + "and not exists (select 1 from org_job c where c.parent_stage_run_id = org_stage_run.id and c.status = 'open') group by assignee_user_id",
        rs -> {
          out.put(rs.getObject(1, UUID.class), rs.getInt(2));
        }, ws);
    return out;
  }

  @Override
  @Transactional(readOnly = true)
  public Map<UUID, Instant> lastAssignedBySeat(UUID ws) {
    Map<UUID, Instant> out = new HashMap<>();
    jdbc.query("select seat_id, max(entered_at) from org_stage_run where workspace_id = ? and seat_id is not null "
        + "group by seat_id", rs -> {
          out.put(rs.getObject(1, UUID.class), rs.getTimestamp(2).toInstant());
        }, ws);
    return out;
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<UUID> lastSeatFor(UUID ws, UUID blueprintId, String nodeId) {
    return jdbc.query("""
        select r.seat_id from org_stage_run r join org_job j on j.id = r.job_id
         where r.workspace_id = ? and j.blueprint_id = ? and r.node_id = ? and r.seat_id is not null
         order by r.entered_at desc, r.id limit 1""", (rs, i) -> rs.getObject(1, UUID.class), ws, blueprintId, nodeId)
        .stream().findFirst();
  }

  @Override
  @Transactional(readOnly = true)
  public List<Station> assignedTo(UUID ws, UUID userId) {
    return jdbc.query("select " + aliased("r", RUN) + ", j.number_text, j.title, j.priority, j.confidential, j.blueprint_id "
        + "from org_stage_run r join org_job j on j.id = r.job_id where r.workspace_id = ? and r.assignee_user_id = ? "
        + "and r.status in ('waiting', 'active') and j.status = 'open'"
        + " and not exists (select 1 from org_job c where c.parent_stage_run_id = r.id and c.status = 'open') order by coalesce(r.due_at, r.entered_at), r.id",
        (rs, i) -> station(rs, ws), ws, userId);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Station> queued(UUID ws) {
    return jdbc.query("select " + aliased("r", RUN) + ", j.number_text, j.title, j.priority, j.confidential, j.blueprint_id "
        + "from org_stage_run r join org_job j on j.id = r.job_id where r.workspace_id = ? and r.status = 'queued' "
        + "and j.status = 'open'"
        + " and not exists (select 1 from org_job c where c.parent_stage_run_id = r.id and c.status = 'open') order by r.entered_at, r.id", (rs, i) -> station(rs, ws), ws);
  }

  @Override
  @Transactional(readOnly = true)
  public Map<Integer, Integer> runningJobsByVersion(UUID ws, UUID blueprintId) {
    Map<Integer, Integer> out = new LinkedHashMap<>();
    jdbc.query("select blueprint_version, count(*) from org_job where workspace_id = ? and blueprint_id = ? "
        + "and status = 'open' group by blueprint_version order by blueprint_version", rs -> {
          out.put(rs.getInt(1), rs.getInt(2));
        }, ws, blueprintId);
    return out;
  }

  // ── Participants, events, comments, files ─────────────────────────────────

  @Override
  @Transactional
  public void addParticipant(UUID ws, UUID jobId, UUID userId, String reason) {
    jdbc.update("insert into org_job_participant (workspace_id, job_id, user_id, reason) values (?, ?, ?, ?) "
        + "on conflict do nothing", ws, jobId, userId, reason);
  }

  @Override
  @Transactional
  public void removeParticipant(UUID ws, UUID jobId, UUID userId, String reason) {
    jdbc.update("delete from org_job_participant where workspace_id = ? and job_id = ? and user_id = ? and reason = ?",
        ws, jobId, userId, reason);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Participant> participants(UUID ws, UUID jobId) {
    return jdbc.query("select user_id, reason from org_job_participant where workspace_id = ? and job_id = ? "
        + "order by added_at", (rs, i) -> new Participant(rs.getObject(1, UUID.class), rs.getString(2)), ws, jobId);
  }

  @Override
  @Transactional
  public void addEvent(UUID ws, UUID jobId, UUID actorUserId, String actorName, String kind, UUID stageRunId,
                       JsonNode payload) {
    jdbc.update("insert into org_job_event (workspace_id, job_id, actor_user_id, actor_name, kind, stage_run_id, payload) "
        + "values (?, ?, ?, ?, ?, ?, ?::jsonb)", ws, jobId, actorUserId, actorName, kind, stageRunId,
        Json.write(payload == null ? Json.obj() : payload));
  }

  @Override
  @Transactional(readOnly = true)
  public List<Event> events(UUID ws, UUID jobId) {
    return jdbc.query("select id, job_id, at, actor_user_id, actor_name, kind, stage_run_id, payload::text "
        + "from org_job_event where workspace_id = ? and job_id = ? order by at, id", (rs, i) -> new Event(
            rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getTimestamp(3).toInstant(),
            rs.getObject(4, UUID.class), rs.getString(5), rs.getString(6), rs.getObject(7, UUID.class),
            Json.read(rs.getString(8))), ws, jobId);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Event> eventsOfKinds(UUID ws, java.util.Collection<String> kinds, Instant since, int limit) {
    if (kinds.isEmpty()) return List.of();
    String marks = String.join(", ", java.util.Collections.nCopies(kinds.size(), "?"));
    List<Object> args = new java.util.ArrayList<>();
    args.add(ws);
    args.addAll(kinds);
    args.add(java.sql.Timestamp.from(since));
    args.add(limit);
    return jdbc.query("select id, job_id, at, actor_user_id, actor_name, kind, stage_run_id, payload::text "
        + "from org_job_event where workspace_id = ? and kind in (" + marks + ") and at >= ? order by at desc, id limit ?",
        (rs, i) -> new Event(
            rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getTimestamp(3).toInstant(),
            rs.getObject(4, UUID.class), rs.getString(5), rs.getString(6), rs.getObject(7, UUID.class),
            Json.read(rs.getString(8))), args.toArray());
  }

  @Override
  @Transactional(readOnly = true)
  public boolean viewedToday(UUID ws, UUID jobId, UUID userId) {
    return jdbc.queryForObject("select exists (select 1 from org_job_event where workspace_id = ? and job_id = ? "
        + "and kind = 'viewed' and actor_user_id = ? and at >= date_trunc('day', now()))", Boolean.class, ws, jobId,
        userId);
  }

  @Override
  @Transactional
  public Comment addComment(UUID ws, UUID jobId, UUID stageRunId, UUID authorUserId, String authorName, String body,
                            List<UUID> mentions) {
    UUID id = jdbc.queryForObject("insert into org_job_comment (workspace_id, job_id, stage_run_id, author_user_id, "
        + "author_name, body, mentions) values (?, ?, ?, ?, ?, ?, ?::uuid[]) returning id", UUID.class, ws, jobId,
        stageRunId, authorUserId, authorName, body, uuidArray(mentions));
    return comments(ws, jobId).stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
  }

  @Override
  @Transactional(readOnly = true)
  public List<Comment> comments(UUID ws, UUID jobId) {
    return jdbc.query("select id, job_id, stage_run_id, author_user_id, author_name, body, mentions::text, created_at "
        + "from org_job_comment where workspace_id = ? and job_id = ? order by created_at, id", (rs, i) -> new Comment(
            rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
            rs.getObject(4, UUID.class), rs.getString(5), rs.getString(6), parseUuids(rs.getString(7)),
            rs.getTimestamp(8).toInstant()), ws, jobId);
  }

  @Override
  @Transactional
  public void attach(UUID ws, UUID jobId, UUID fileId, UUID stageRunId, UUID addedByUserId, String addedByName) {
    jdbc.update("update files set workspace_id = ? where id = ?", ws, fileId);
    jdbc.update("insert into org_job_file (workspace_id, job_id, file_id, stage_run_id, added_by_user_id, added_by_name) "
        + "values (?, ?, ?, ?, ?, ?) on conflict do nothing", ws, jobId, fileId, stageRunId, addedByUserId, addedByName);
  }

  @Override
  @Transactional(readOnly = true)
  public boolean fileOwnedBy(UUID fileId, UUID userId) {
    return jdbc.queryForObject("select exists (select 1 from files where id = ? and user_id = ? and workspace_id is null)",
        Boolean.class, fileId, userId);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Attachment> attachments(UUID ws, UUID jobId) {
    return jdbc.query("select f.id, f.filename, f.content_type, f.size_bytes, jf.stage_run_id, jf.added_by_name, jf.added_at "
        + "from org_job_file jf join files f on f.id = jf.file_id where jf.workspace_id = ? and jf.job_id = ? "
        + "order by jf.added_at", (rs, i) -> new Attachment(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
            (Long) rs.getObject(4), rs.getObject(5, UUID.class), rs.getString(6), rs.getTimestamp(7).toInstant()),
        ws, jobId);
  }

  // ── Row mappers ───────────────────────────────────────────────────────────

  private static String aliased(String alias, String columns) {
    StringBuilder sb = new StringBuilder();
    for (String col : columns.replace("\n", " ").split(",")) {
      if (sb.length() > 0) sb.append(", ");
      sb.append(alias).append('.').append(col.trim());
    }
    return sb.toString();
  }

  private static String uuidArray(List<UUID> ids) {
    StringBuilder sb = new StringBuilder("{");
    for (int i = 0; i < ids.size(); i++) sb.append(i == 0 ? "" : ",").append(ids.get(i));
    return sb.append('}').toString();
  }

  private static List<UUID> parseUuids(String array) {
    List<UUID> out = new ArrayList<>();
    if (array == null || array.length() <= 2) return out;
    for (String s : array.substring(1, array.length() - 1).split(",")) if (!s.isBlank()) out.add(UUID.fromString(s));
    return out;
  }

  private static Instant at(ResultSet rs, int col) throws SQLException {
    Timestamp t = rs.getTimestamp(col);
    return t == null ? null : t.toInstant();
  }

  private static Job job(ResultSet rs, int i) throws SQLException {
    var wanted = rs.getDate(11);
    return new Job(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getObject(4, UUID.class),
        rs.getInt(5), rs.getObject(6, UUID.class), rs.getObject(7, UUID.class), rs.getString(8), rs.getString(9),
        rs.getString(10), wanted == null ? null : wanted.toLocalDate(), rs.getBoolean(12), rs.getString(13),
        Json.read(rs.getString(14)), Json.read(rs.getString(15)), Json.read(rs.getString(16)), rs.getInt(17),
        rs.getObject(18, UUID.class), rs.getString(19), rs.getObject(20, UUID.class), rs.getString(21), rs.getString(22),
        rs.getObject(23, UUID.class), at(rs, 24), at(rs, 25), rs.getLong(26));
  }

  private static Run run(ResultSet rs, int i) throws SQLException {
    return new Run(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getString(4),
        rs.getString(5), rs.getString(6), rs.getInt(7), rs.getObject(8, UUID.class), rs.getObject(9, UUID.class),
        rs.getObject(10, UUID.class), rs.getString(11), rs.getObject(12, UUID.class), rs.getString(13),
        Json.read(rs.getString(14)), at(rs, 15), at(rs, 16), at(rs, 17), at(rs, 18), Json.read(rs.getString(19)),
        rs.getBoolean(20), Json.read(rs.getString(21)), rs.getString(22), rs.getObject(23, UUID.class), rs.getObject(24, UUID.class));
  }

  private static Station station(ResultSet rs, UUID ws) throws SQLException {
    return new Station(run(rs, 0), rs.getString(25), rs.getString(26), rs.getString(27), rs.getBoolean(28),
        rs.getObject(29, UUID.class), ws);
  }
}
