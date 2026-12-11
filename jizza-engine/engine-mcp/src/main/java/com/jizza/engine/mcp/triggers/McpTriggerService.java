package com.jizza.engine.mcp.triggers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.enums.ActionType;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.mcp.McpServerDto;
import com.jizza.engine.api.mcp.McpServers;
import com.jizza.engine.api.mcp.McpToolDto;
import com.jizza.engine.api.mcp.McpTriggers;
import com.jizza.engine.api.tool.ToolResult;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workflow.WorkflowEngine;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * G27: {@link McpTriggers} over the {@code mcp_triggers} table. Only a tool marked as only reading
 * can be checked on a timer, so a trigger never changes anything in the app. Workflows it starts
 * are fixed workflows: nothing here decides whether to start one, a new item does.
 */
@Service
public class McpTriggerService implements McpTriggers {

  private static final Logger log = LoggerFactory.getLogger(McpTriggerService.class);

  /** Ids kept per trigger, newest last; older ones fall off. */
  static final int MAX_SEEN = 2_000;
  /** A burst of new items starts at most this many runs per workflow. */
  static final int MAX_RUNS_PER_CHECK = 20;
  static final int SAMPLE = 5;

  private static final String COLUMNS = """
      t.id, t.server_id, s.name, t.label, t.tool, t.arguments::text, t.items_path, t.id_field,
      t.poll_interval_minutes, t.enabled, t.last_polled_at, t.last_error, t.last_found,
      (select coalesce(string_agg(w.id::text, ','), '') from workflows w
        where w.mcp_trigger_id = t.id and w.deleted_at is null)
      from mcp_triggers t join mcp_servers s on s.id = t.server_id""";

  private final JdbcTemplate jdbc;
  private final McpServers servers;
  private final ObjectProvider<WorkflowEngine> engine;
  private final boolean enabled;

  public McpTriggerService(JdbcTemplate jdbc, McpServers servers,
                           ObjectProvider<WorkflowEngine> engine,
                           @Value("${jizza.mcp.triggers.enabled:true}") boolean enabled) {
    this.jdbc = jdbc;
    this.servers = servers;
    this.engine = engine;
    this.enabled = enabled;
  }

  @Override
  public List<Trigger> list(UUID userId) {
    return jdbc.query("select " + COLUMNS + " where t.user_id = ? order by s.name, t.label",
        (rs, i) -> row(rs), userId);
  }

  private Trigger owned(UUID userId, UUID triggerId) {
    return jdbc.query("select " + COLUMNS + " where t.id = ? and t.user_id = ?",
        (rs, i) -> row(rs), triggerId, userId).stream().findFirst()
        .orElseThrow(() -> new NotFoundException("Trigger", triggerId));
  }

  @Override
  public Trigger create(UUID userId, UUID serverId, Settings s) {
    McpServerDto server = server(userId, serverId);
    if (s == null || blank(s.tool())) throw new ValidationException("Pick the tool Jizza should check");
    String tool = readOnlyTool(server, s.tool());
    String label = blank(s.label()) ? "New from " + tool : s.label().strip();
    UUID id = jdbc.queryForObject("""
        insert into mcp_triggers (user_id, server_id, label, tool, arguments, items_path, id_field,
                                  poll_interval_minutes, enabled)
        values (?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?) returning id""", UUID.class,
        userId, serverId, limit(label, 120), tool, args(s.arguments()), trim(s.itemsPath()),
        trim(s.idField()), interval(s.pollIntervalMinutes(), 5),
        s.enabled() == null || s.enabled());
    return owned(userId, id);
  }

  @Override
  public Trigger update(UUID userId, UUID triggerId, Settings s) {
    Trigger t = owned(userId, triggerId);
    String tool = s == null || blank(s.tool()) || s.tool().equals(t.tool()) ? t.tool()
        : readOnlyTool(server(userId, t.serverId()), s.tool());
    boolean changedWhat = !tool.equals(t.tool())
        || s != null && s.arguments() != null && !s.arguments().equals(t.arguments())
        || s != null && s.itemsPath() != null && !s.itemsPath().equals(nz(t.itemsPath()))
        || s != null && s.idField() != null && !s.idField().equals(nz(t.idField()));
    jdbc.update("""
        update mcp_triggers set label = ?, tool = ?, arguments = ?::jsonb, items_path = ?,
               id_field = ?, poll_interval_minutes = ?, enabled = ?
         where id = ? and user_id = ?""",
        s == null || blank(s.label()) ? t.label() : limit(s.label().strip(), 120), tool,
        s == null || s.arguments() == null ? args(t.arguments()) : args(s.arguments()),
        s == null || s.itemsPath() == null ? t.itemsPath() : trim(s.itemsPath()),
        s == null || s.idField() == null ? t.idField() : trim(s.idField()),
        interval(s == null ? null : s.pollIntervalMinutes(), t.pollIntervalMinutes()),
        s == null || s.enabled() == null ? t.enabled() : s.enabled(), triggerId, userId);
    // What it looks at changed: start again from a fresh baseline, so old items are not "new".
    if (changedWhat) {
      jdbc.update("update mcp_triggers set seen_ids = '[]'::jsonb, last_polled_at = null where id = ?",
          triggerId);
    }
    return owned(userId, triggerId);
  }

  @Override
  public void delete(UUID userId, UUID triggerId) {
    owned(userId, triggerId);
    jdbc.update("delete from mcp_triggers where id = ? and user_id = ?", triggerId, userId);
  }

  @Override
  public Check test(UUID userId, UUID triggerId) {
    Trigger t = owned(userId, triggerId);
    Fetched f = fetch(t);
    if (f.error() != null) return new Check(false, f.error(), 0, 0, List.of(), 0);
    List<JsonNode> fresh = unseen(seen(triggerId), f.items(), t.idField());
    return new Check(true, null, f.items().size(), fresh.size(),
        fresh.stream().limit(SAMPLE).toList(), 0);
  }

  @Override
  public void setWorkflowTrigger(UUID userId, UUID workflowId, UUID triggerId) {
    if (triggerId != null) owned(userId, triggerId);
    int n = jdbc.update("update workflows set mcp_trigger_id = ? where id = ? and user_id = ? "
        + "and deleted_at is null", triggerId, workflowId, userId);
    if (n == 0) throw new NotFoundException("Workflow", workflowId);
  }

  /** Every minute: checks the triggers whose interval has come round. */
  @Scheduled(fixedDelayString = "${jizza.mcp.triggers.check-interval:PT1M}",
      initialDelayString = "${jizza.mcp.triggers.initial-delay:PT1M}")
  public void checkDue() {
    if (!enabled) return;
    List<UUID> due = jdbc.queryForList("""
        select t.id from mcp_triggers t join mcp_servers s on s.id = t.server_id
         where t.enabled and s.enabled
           and (t.last_polled_at is null
             or t.last_polled_at + make_interval(mins => t.poll_interval_minutes) <= now())""",
        UUID.class);
    for (UUID id : due) {
      try {
        check(id);
      } catch (RuntimeException e) {
        log.warn("MCP trigger {} could not be checked", id, e);
      }
    }
  }

  @Override
  public Check check(UUID triggerId) {
    Trigger t = jdbc.query("select " + COLUMNS + " where t.id = ?", (rs, i) -> row(rs), triggerId)
        .stream().findFirst().orElseThrow(() -> new NotFoundException("Trigger", triggerId));
    UUID owner = jdbc.queryForObject("select user_id from mcp_triggers where id = ?", UUID.class,
        triggerId);
    Fetched f = fetch(t);
    if (f.error() != null) {
      jdbc.update("update mcp_triggers set last_polled_at = now(), last_error = ? where id = ?",
          limit(f.error(), 1000), triggerId);
      return new Check(false, f.error(), 0, 0, List.of(), 0);
    }
    boolean baseline = t.lastPolledAt() == null;
    List<String> seen = seen(triggerId);
    List<JsonNode> fresh = baseline ? List.of() : unseen(seen, f.items(), t.idField());
    jdbc.update("""
        update mcp_triggers set seen_ids = ?::jsonb, last_polled_at = now(), last_error = null,
               last_found = ? where id = ?""",
        Json.write(remember(seen, f.items(), t.idField())), fresh.size(), triggerId);
    int runs = fresh.isEmpty() ? 0 : start(t, owner, fresh);
    if (!fresh.isEmpty()) tellListeners(owner, t, fresh);
    return new Check(true, null, f.items().size(), fresh.size(),
        fresh.stream().limit(SAMPLE).toList(), runs);
  }

  private List<com.jizza.engine.api.mcp.NewItemListener> listeners = List.of();

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setListeners(List<com.jizza.engine.api.mcp.NewItemListener> listeners) {
    this.listeners = listeners == null ? List.of() : listeners;
  }

  /** G29: watches on this check see each new item too; one failing never stops the others. */
  private void tellListeners(UUID owner, Trigger t, List<JsonNode> fresh) {
    for (var l : listeners) {
      try {
        l.onNewItems(owner, t.id(), t.serverName(), fresh.stream().limit(MAX_RUNS_PER_CHECK).toList());
      } catch (RuntimeException e) {
        log.warn("A listener on MCP trigger {} failed", t.id(), e);
      }
    }
  }

  private int start(Trigger t, UUID owner, List<JsonNode> fresh) {
    WorkflowEngine runner = engine.getIfAvailable();
    if (runner == null) return 0;
    ObjectNode about = Json.obj().put("mcpTriggerId", t.id().toString())
        .put("app", t.serverName()).put("trigger", t.label()).put("tool", t.tool())
        .put("source", "mcp").put("at", Instant.now().toString());
    int started = 0;
    var listeners = jdbc.query("""
        select id, version from workflows
         where mcp_trigger_id = ? and user_id = ? and deleted_at is null and not disabled""",
        (rs, i) -> new Object[] {rs.getObject(1, UUID.class), rs.getInt(2)}, t.id(), owner);
    for (Object[] w : listeners) {
      for (JsonNode item : fresh.stream().limit(MAX_RUNS_PER_CHECK).toList()) {
        try {
          runner.start((UUID) w[0], (Integer) w[1], input(item, about), "trigger:mcp:" + t.id());
          started++;
        } catch (RuntimeException e) {
          log.warn("MCP trigger {} could not start workflow {}", t.id(), w[0], e);
          break;
        }
      }
    }
    return started;
  }

  static ObjectNode input(JsonNode item, JsonNode about) {
    ObjectNode input = item != null && item.isObject() ? ((ObjectNode) item).deepCopy() : Json.obj();
    if (item != null && !item.isObject()) input.set("item", item);
    input.set("_trigger", about);
    return input;
  }

  // ── Fetching and comparing ─────────────────────────────────────────────────

  record Fetched(List<JsonNode> items, String error) {}

  private Fetched fetch(Trigger t) {
    ToolResult result;
    try {
      result = servers.call(t.serverId(), t.tool(), t.arguments());
    } catch (RuntimeException e) {
      return new Fetched(List.of(), String.valueOf(e.getMessage()));
    }
    if (!result.ok()) return new Fetched(List.of(), result.error());
    try {
      return new Fetched(items(result.output(), t.itemsPath()), null);
    } catch (ValidationException e) {
      return new Fetched(List.of(), e.getMessage());
    }
  }

  /** The list at {@code itemsPath}, the output itself when it is a list, or its only list field. */
  static List<JsonNode> items(JsonNode output, String itemsPath) {
    JsonNode node = output == null ? Json.obj() : output;
    if (itemsPath != null && !itemsPath.isBlank()) {
      for (String part : itemsPath.split("\\.")) node = node.path(part);
    } else if (!node.isArray() && node.isObject()) {
      JsonNode only = null;
      int lists = 0;
      for (var it = node.fields(); it.hasNext(); ) {
        var e = it.next();
        if (e.getValue().isArray()) {
          only = e.getValue();
          lists++;
        }
      }
      if (lists == 1) node = only;
    }
    if (!node.isArray()) {
      throw new ValidationException("The tool's answer has no list of items"
          + (itemsPath == null || itemsPath.isBlank() ? "; set where the list is" : " at '" + itemsPath + "'"));
    }
    List<JsonNode> list = new ArrayList<>();
    node.forEach(list::add);
    return list;
  }

  static String idOf(JsonNode item, String idField) {
    if (item == null) return null;
    if (!item.isObject()) return item.isValueNode() ? item.asText() : null;
    JsonNode id = item;
    for (String part : (idField == null || idField.isBlank() ? "id" : idField).split("\\.")) {
      id = id.path(part);
    }
    return id.isMissingNode() || id.isNull() ? null : id.asText();
  }

  static List<JsonNode> unseen(List<String> seen, List<JsonNode> items, String idField) {
    Set<String> known = new HashSet<>(seen);
    return items.stream().filter(item -> {
      String id = idOf(item, idField);
      return id != null && !known.contains(id);
    }).toList();
  }

  static ArrayNode remember(List<String> seen, List<JsonNode> items, String idField) {
    LinkedHashSet<String> ids = new LinkedHashSet<>(seen);
    for (JsonNode item : items) {
      String id = idOf(item, idField);
      if (id != null) {
        ids.remove(id);
        ids.add(id);
      }
    }
    List<String> kept = new ArrayList<>(ids);
    if (kept.size() > MAX_SEEN) kept = kept.subList(kept.size() - MAX_SEEN, kept.size());
    ArrayNode out = Json.mapper().createArrayNode();
    kept.forEach(out::add);
    return out;
  }

  private List<String> seen(UUID triggerId) {
    String raw = jdbc.queryForObject("select seen_ids::text from mcp_triggers where id = ?",
        String.class, triggerId);
    List<String> out = new ArrayList<>();
    Json.read(raw == null ? "[]" : raw).forEach(n -> out.add(n.asText()));
    return out;
  }

  // ── Helpers ────────────────────────────────────────────────────────────────

  private McpServerDto server(UUID userId, UUID serverId) {
    McpServerDto server = serverId == null ? null : servers.find(serverId).orElse(null);
    if (server == null || !userId.equals(server.userId())) throw new NotFoundException("MCP server", serverId);
    return server;
  }

  /** Only a tool that only reads may be called on a timer. */
  static String readOnlyTool(McpServerDto server, String tool) {
    McpToolDto found = server.tools() == null ? null : server.tools().stream()
        .filter(x -> tool.equals(x.toolName()) || tool.equals(x.name())).findFirst().orElse(null);
    if (found == null) throw new ValidationException(server.name() + " has no tool called " + tool);
    if (found.actionType() != ActionType.READ) {
      throw new ValidationException(tool + " changes something in " + server.name()
          + ", so Jizza won't call it on a timer. Pick a tool that only reads, or mark it as reading only.");
    }
    return found.name();
  }

  private static Trigger row(ResultSet rs) throws SQLException {
    Timestamp polled = rs.getTimestamp(11);
    String ids = rs.getString(14);
    List<UUID> workflowIds = new ArrayList<>();
    if (ids != null && !ids.isBlank()) for (String id : ids.split(",")) workflowIds.add(UUID.fromString(id));
    return new Trigger(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
        rs.getString(4), rs.getString(5), Json.read(rs.getString(6)), rs.getString(7),
        rs.getString(8), rs.getInt(9), rs.getBoolean(10), polled == null ? null : polled.toInstant(),
        rs.getString(12), rs.getInt(13), workflowIds);
  }

  private static String args(JsonNode args) {
    if (args == null || args.isNull()) return "{}";
    if (!args.isObject()) throw new ValidationException("The tool's inputs must be an object");
    return Json.write(args);
  }

  private static int interval(Integer minutes, int fallback) {
    int m = minutes == null ? fallback : minutes;
    if (m < 1 || m > 1440) throw new ValidationException("Check every 1 to 1440 minutes");
    return m;
  }

  private static boolean blank(String s) {
    return s == null || s.isBlank();
  }

  private static String trim(String s) {
    return blank(s) ? null : s.strip();
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }

  private static String limit(String s, int max) {
    return s == null || s.length() <= max ? s : s.substring(0, max);
  }
}
