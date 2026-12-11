package com.jizza.engine.chat.history;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.tool.JsonSchemas;
import com.jizza.engine.api.tool.ToolCall;
import com.jizza.engine.api.tool.ToolProvider;
import com.jizza.engine.api.tool.ToolResult;
import com.jizza.engine.api.tool.ToolSpec;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.persistence.entity.AgentEntity;
import com.jizza.engine.persistence.repository.AgentRepository;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * {@code chat_history_search} (G10): "what did we decide about the launch budget last month?".
 *
 * <p>Memory keeps the facts worth keeping; this finds the conversation itself, across every chat
 * and thread the user has, so Jizza can quote what was said and link to it. Only Jizza gets it:
 * specialists see memory through their own domains, and old chats cut across all of them.
 *
 * <p>Matching is on words (the messages' full-text index), any of the words given, best match
 * first. It only reads.
 */
@Component
public class ChatHistoryToolProvider implements ToolProvider {

  public static final String SEARCH = "chat_history_search";
  static final int DEFAULT_LIMIT = 8;
  static final int MAX_LIMIT = 20;
  static final int MAX_WORDS = 12;

  private final AgentRepository agents;
  private final JdbcTemplate jdbc;
  private final ToolSpec spec;

  public ChatHistoryToolProvider(AgentRepository agents, JdbcTemplate jdbc) {
    this.agents = agents;
    this.jdbc = jdbc;
    this.spec = new ToolSpec(SEARCH,
        "Search the user's past conversations with you (every chat and thread, not just this one) "
            + "for what was said. Use it when the user asks what was decided, said or asked before "
            + "(\"what did we decide about the budget last month?\", \"the hotel you suggested in "
            + "March\"), after memory_recall has no clear answer. Give the words likely to appear "
            + "in the messages; any of them may match, best first. Try other words once if nothing "
            + "comes back. Quote what you found with its date and give the chat link.",
        JsonSchemas.object(new LinkedHashMap<>(Map.of(
            "query", JsonSchemas.string("Words likely to appear in the messages"),
            "since", JsonSchemas.string("Only messages on or after this date, YYYY-MM-DD"),
            "until", JsonSchemas.string("Only messages on or before this date, YYYY-MM-DD"),
            "limit", Json.obj().put("type", "integer")
                .put("description", "How many messages, 1 to " + MAX_LIMIT + " (default "
                    + DEFAULT_LIMIT + ")"))),
            List.of("query")));
  }

  @Override
  public List<ToolSpec> toolsFor(UUID agentId) {
    return orchestrator(agentId).isPresent() ? List.of(spec) : List.of();
  }

  @Override
  public boolean supports(UUID agentId, String toolName) {
    return SEARCH.equals(toolName) && orchestrator(agentId).isPresent();
  }

  /** The search words can be personal; the audit log notes the call, not what it looked for. */
  @Override
  public boolean redactArguments(String toolName) { return true; }

  @Override
  public ToolResult invoke(UUID agentId, ToolCall call) {
    Optional<AgentEntity> jizza = orchestrator(agentId);
    if (jizza.isEmpty()) return ToolResult.error("Only Jizza can search past chats");
    JsonNode args = call.args() == null ? Json.obj() : call.args();
    String query = orQuery(args.path("query").asText(""));
    if (query.isEmpty()) return ToolResult.error("'query' needs at least one word to look for");
    Timestamp since;
    Timestamp until;
    try {
      since = day(args.path("since").asText(""), false);
      until = day(args.path("until").asText(""), true);
    } catch (DateTimeParseException e) {
      return ToolResult.error("Dates must look like 2026-11-30");
    }
    int limit = Math.max(1, Math.min(MAX_LIMIT, args.path("limit").asInt(DEFAULT_LIMIT)));

    List<Object> params = new ArrayList<>(List.of(query, jizza.get().getUserId()));
    StringBuilder sql = new StringBuilder("""
        select m.id, m.conversation_id, m.role, m.created_at, c.title, c.kind,
               ts_headline('simple', m.content, q, 'MaxWords=35, MinWords=12, ShortWord=2') as snippet,
               ts_rank(to_tsvector('simple', m.content), q) as rank
          from messages m
          join conversations c on c.id = m.conversation_id,
               websearch_to_tsquery('simple', ?) q
         where c.user_id = ?
           and m.role in ('user', 'assistant')
           and m.status = 'complete'
           and to_tsvector('simple', m.content) @@ q
        """);
    if (since != null) { sql.append(" and m.created_at >= ?"); params.add(since); }
    if (until != null) { sql.append(" and m.created_at < ?"); params.add(until); }
    sql.append(" order by rank desc, m.created_at desc limit ?");
    params.add(limit);

    List<ObjectNode> hits = jdbc.query(sql.toString(), (rs, i) -> {
      ObjectNode hit = Json.obj();
      String conversationId = rs.getString("conversation_id");
      hit.put("date", rs.getTimestamp("created_at").toInstant().toString());
      hit.put("who", "user".equals(rs.getString("role")) ? "the user" : "you");
      String title = rs.getString("title");
      hit.put("chat", title == null || title.isBlank() ? "Untitled chat" : title);
      if ("thread".equals(rs.getString("kind"))) hit.put("thread", true);
      hit.put("said", rs.getString("snippet"));
      hit.put("link", "/chat?conversationId=" + conversationId);
      return hit;
    }, params.toArray());

    ObjectNode out = Json.obj();
    ArrayNode found = out.putArray("found");
    hits.forEach(found::add);
    out.put("note", hits.isEmpty()
        ? "No past message shares those words. Try other words the user would have used, or say "
            + "you couldn't find it."
        : "Best matches first. The snippets are cut; quote only what they show, with the date, "
            + "and give the link so the user can open the chat.");
    return ToolResult.ok(out);
  }

  /**
   * The user's words as an any-of web search: plain words only, so nothing in them can change the
   * query's meaning ("-", quotes and "or" are web-search syntax).
   */
  static String orQuery(String text) {
    Set<String> words = new LinkedHashSet<>();
    for (String w : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
      if (w.length() < 2 || w.equals("or") || w.equals("and")) continue;
      words.add(w);
      if (words.size() == MAX_WORDS) break;
    }
    return String.join(" or ", words);
  }

  /** Midnight UTC that day, or the next midnight for an inclusive end date. */
  static Timestamp day(String text, boolean end) {
    String s = text == null ? "" : text.strip();
    if (s.isEmpty()) return null;
    LocalDate date = LocalDate.parse(s.length() > 10 ? s.substring(0, 10) : s);
    if (end) date = date.plusDays(1);
    return Timestamp.from(date.atStartOfDay().toInstant(ZoneOffset.UTC));
  }

  private Optional<AgentEntity> orchestrator(UUID agentId) {
    return agentId == null ? Optional.empty()
        : agents.findById(agentId).filter(AgentEntity::isOrchestrator);
  }
}
