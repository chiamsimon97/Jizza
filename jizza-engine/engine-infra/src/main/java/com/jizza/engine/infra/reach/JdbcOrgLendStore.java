package com.jizza.engine.infra.reach;

import com.jizza.engine.api.reach.OrgLendStore;
import com.jizza.engine.api.util.Json;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** {@link OrgLendStore} over the {@code org_connection_lends} table. */
@Component
public class JdbcOrgLendStore implements OrgLendStore {

  private static final String COLUMNS =
      "id, workspace_id, kind, source_id, position_id, tools, ask_first, lent_by, created_at";

  private final JdbcTemplate jdbc;

  public JdbcOrgLendStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  private static Lend row(ResultSet rs, int i) throws SQLException {
    return new Lend(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
        rs.getObject(4, UUID.class), rs.getObject(5, UUID.class),
        OrgLendStore.names(Json.read(rs.getString(6))), rs.getBoolean(7), rs.getObject(8, UUID.class),
        rs.getTimestamp(9).toInstant());
  }

  @Override
  @Transactional(readOnly = true)
  public List<Lend> list(UUID workspaceId) {
    return jdbc.query("select " + COLUMNS + " from org_connection_lends where workspace_id = ? order by created_at",
        JdbcOrgLendStore::row, workspaceId);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Lend> find(UUID workspaceId, UUID id) {
    return jdbc.query("select " + COLUMNS + " from org_connection_lends where workspace_id = ? and id = ?",
        JdbcOrgLendStore::row, workspaceId, id).stream().findFirst();
  }

  @Override
  @Transactional
  public Lend insert(UUID workspaceId, String kind, UUID sourceId, UUID positionId, List<String> tools,
                     boolean askFirst, UUID lentBy) {
    return jdbc.queryForObject("""
        insert into org_connection_lends (workspace_id, kind, source_id, position_id, tools, ask_first, lent_by)
        values (?, ?, ?, ?, ?::jsonb, ?, ?) returning\s""" + COLUMNS,
        JdbcOrgLendStore::row, workspaceId, kind, sourceId, positionId,
        Json.write(tools == null ? List.of() : tools), askFirst, lentBy);
  }

  @Override
  @Transactional
  public boolean delete(UUID workspaceId, UUID id) {
    return jdbc.update("delete from org_connection_lends where workspace_id = ? and id = ?", workspaceId, id) > 0;
  }

  @Override
  @Transactional(readOnly = true)
  public List<AgentChoice> agentChoices(UUID userId) {
    return jdbc.query("select workspace_id, kind, source_id, agent_ids from lent_app_agents where user_id = ?",
        (rs, i) -> new AgentChoice(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, UUID.class),
            OrgLendStore.names(Json.read(rs.getString(4))).stream().map(UUID::fromString).toList()),
        userId);
  }

  @Override
  @Transactional
  public void chooseAgents(UUID userId, UUID workspaceId, String kind, UUID sourceId, List<UUID> agentIds) {
    String ids = Json.write((agentIds == null ? List.<UUID>of() : agentIds).stream().map(UUID::toString).toList());
    jdbc.update("""
        insert into lent_app_agents (user_id, workspace_id, kind, source_id, agent_ids)
        values (?, ?, ?, ?, ?::jsonb)
        on conflict (user_id, workspace_id, kind, source_id)
        do update set agent_ids = excluded.agent_ids, updated_at = now()""",
        userId, workspaceId, kind, sourceId, ids);
  }
}
