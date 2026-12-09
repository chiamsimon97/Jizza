package com.jizza.engine.infra.reach;

import com.jizza.engine.api.reach.AppInventory;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link AppInventory} read straight from the tables that hold each way in. Read-only: it never
 * changes a server, connector, recording or device.
 */
@Component
public class JdbcAppInventory implements AppInventory {

  /** A device seen within this long counts as online. */
  private static final Duration ONLINE = Duration.ofMinutes(10);

  private final JdbcTemplate jdbc;

  public JdbcAppInventory(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  @Transactional(readOnly = true)
  public List<Source> sources(UUID userId) {
    List<Source> out = new ArrayList<>();
    jdbc.query("""
        select id, name, url, status, enabled,
               coalesce(jsonb_array_length(case when jsonb_typeof(tools) = 'array' then tools else '[]'::jsonb end), 0)
          from mcp_servers where user_id = ? order by name""",
        rs -> {
          out.add(new Source("mcp", rs.getString(1), rs.getString(2), rs.getString(3),
              "connected".equals(rs.getString(4)) && rs.getBoolean(5), rs.getInt(6), null));
        }, userId);
    jdbc.query("""
        select c.id, c.service_name, c.base_url, c.status,
               coalesce(nullif((select count(*) from service_actions a where a.connection_id = c.id), 0),
                        (select count(*) from generated_tools g where g.connection_id = c.id and g.enabled))
          from connections c where c.user_id = ? order by c.service_name""",
        rs -> {
          out.add(new Source("api", rs.getString(1), rs.getString(2), rs.getString(3),
              "connected".equalsIgnoreCase(rs.getString(4)), rs.getInt(5), null));
        }, userId);
    jdbc.query("""
        select id, name, coalesce(nullif(start_url, ''), app), step_count, workflow_id
          from web_recordings where owner_id = ? and status = 'saved' order by updated_at desc""",
        rs -> {
          String workflow = rs.getString(5);
          out.add(new Source("recording", rs.getString(1), rs.getString(2), rs.getString(3),
              workflow != null, rs.getInt(4), workflow));
        }, userId);
    return out;
  }

  @Override
  @Transactional(readOnly = true)
  public List<RpaAgent> rpaAgents(UUID userId) {
    Instant since = Instant.now().minus(ONLINE);
    return jdbc.query("""
        select id, name, platform, last_seen_at from devices
         where owner_user_id = ? and revoked_at is null and status <> 'revoked'
         order by created_at""",
        (rs, i) -> {
          var seen = rs.getTimestamp(4);
          return new RpaAgent(rs.getString(1), rs.getString(2), rs.getString(3),
              seen != null && seen.toInstant().isAfter(since));
        }, userId);
  }
}
