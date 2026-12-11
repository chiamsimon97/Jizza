package com.jizza.engine.infra.health;

import com.jizza.engine.api.activity.HealthReport;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** {@link HealthReport} read straight from runs, the audit log, schedules and the inbox. */
@Component
public class JdbcHealthReport implements HealthReport {

  static final int TOP = 10;

  private final JdbcTemplate jdbc;

  public JdbcHealthReport(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  @Transactional(readOnly = true)
  public Report report(UUID userId, Instant since) {
    Timestamp from = Timestamp.from(since);
    return Report.of(since, runs(userId, from), tools(userId, from), schedules(userId, from),
        waiting(userId, from));
  }

  /** Routine runs that ended failed, one line per workflow. */
  private Section runs(UUID userId, Timestamp from) {
    List<Problem> items = jdbc.query("""
        select w.name, count(*),
               max(r.updated_at),
               (array_agg(r.id order by r.updated_at desc))[1],
               (array_agg(coalesce(r.context->>'error', r.current_node) order by r.updated_at desc))[1]
          from workflow_runs r join workflows w on w.id = r.workflow_id
         where r.user_id = ? and r.status = 'failed' and r.updated_at >= ?
         group by w.id, w.name order by 3 desc limit ?""",
        (rs, i) -> new Problem(rs.getString(1), detail(rs.getString(5)), rs.getInt(2), at(rs, 3),
            "/runs?run=" + rs.getString(4)), userId, from, TOP);
    return new Section(total("""
        select count(*) from workflow_runs where user_id = ? and status = 'failed' and updated_at >= ?""",
        userId, from), items);
  }

  /** Tool calls that came back with an error, and calls to connected services that failed. */
  private Section tools(UUID userId, Timestamp from) {
    List<Problem> items = new ArrayList<>(jdbc.query("""
        select target, count(*), max(created_at),
               (array_agg(detail->>'error' order by created_at desc))[1]
          from audit_log
         where user_id = ? and action = 'tool.result.error' and created_at >= ?
         group by target order by 2 desc, 3 desc limit ?""",
        (rs, i) -> new Problem(rs.getString(1), detail(rs.getString(4)), rs.getInt(2), at(rs, 3),
            "/activity"), userId, from, TOP));
    items.addAll(jdbc.query("""
        select c.service_name || coalesce(': ' || s.ref_name, ''), count(*), max(s.created_at),
               (array_agg(s.error order by s.created_at desc))[1], c.id
          from service_runs s join connections c on c.id = s.connection_id
         where c.user_id = ? and s.status = 'error' and s.kind <> 'test' and s.created_at >= ?
         group by c.id, c.service_name, s.ref_name order by 2 desc, 3 desc limit ?""",
        (rs, i) -> new Problem(rs.getString(1), detail(rs.getString(4)), rs.getInt(2), at(rs, 3),
            "/connectors"), userId, from, TOP));
    items.sort((a, b) -> b.times() != a.times() ? Integer.compare(b.times(), a.times())
        : b.lastAt().compareTo(a.lastAt()));
    int total = total("""
        select count(*) from audit_log
         where user_id = ? and action = 'tool.result.error' and created_at >= ?""", userId, from)
        + total("""
        select count(*) from service_runs s join connections c on c.id = s.connection_id
         where c.user_id = ? and s.status = 'error' and s.kind <> 'test' and s.created_at >= ?""",
        userId, from);
    return new Section(total, items.size() > TOP ? items.subList(0, TOP) : items);
  }

  /** Scheduled jobs whose latest run failed, with how often they failed in the window. */
  private Section schedules(UUID userId, Timestamp from) {
    List<Problem> items = jdbc.query("""
        select t.title, t.last_result, t.last_run_at, t.id,
               (select count(*) from audit_log a
                 where a.user_id = t.user_id and a.action = 'task.failed' and a.target = t.title
                   and a.created_at >= ?)
          from scheduled_tasks t
         where t.user_id = ? and t.last_result like 'Failed:%' and t.last_run_at >= ?
           and t.status <> 'cancelled'
         order by t.last_run_at desc limit ?""",
        (rs, i) -> new Problem(rs.getString(1), detail(strip(rs.getString(2))),
            Math.max(1, rs.getInt(5)), at(rs, 3), "/tasks/agent?focus=" + rs.getString(4)),
        from, userId, from, TOP);
    return new Section(total("""
        select count(*) from scheduled_tasks
         where user_id = ? and last_result like 'Failed:%' and last_run_at >= ? and status <> 'cancelled'""",
        userId, from), items);
  }

  /**
   * Questions to you that ran out of time, or have sat unanswered for over a day: work that
   * stopped because nobody answered.
   */
  private Section waiting(UUID userId, Timestamp from) {
    String where = " " + """
         where user_id = ? and kind <> 'info'
           and ((status = 'expired' and coalesce(answered_at, expires_at, created_at) >= ?)
             or (status in ('unread', 'read') and created_at < now() - interval '1 day'))""";
    List<Problem> items = jdbc.query("""
        select coalesce(body, 'A question'), status, created_at, id from notifications""" + where
        + " order by created_at desc limit ?",
        (rs, i) -> new Problem(rs.getString(1),
            "expired".equals(rs.getString(2)) ? "Ran out of time" : "Still waiting for you", 1,
            at(rs, 3), "/notifications?focus=" + rs.getString(4)), userId, from, TOP);
    return new Section(total("select count(*) from notifications " + where, userId, from), items);
  }

  private int total(String sql, Object... args) {
    Integer n = jdbc.queryForObject(sql, Integer.class, args);
    return n == null ? 0 : n;
  }

  private static Instant at(ResultSet rs, int col) throws SQLException {
    Timestamp t = rs.getTimestamp(col);
    return t == null ? null : t.toInstant();
  }

  static String strip(String result) {
    if (result == null) return null;
    return result.startsWith("Failed:") ? result.substring(7).trim() : result;
  }

  static String detail(String text) {
    if (text == null || text.isBlank()) return null;
    String one = text.strip().replaceAll("\\s+", " ");
    return one.length() <= 200 ? one : one.substring(0, 199) + "…";
  }
}
