package com.jizza.platform.usecase.organization;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.dto.AuditEntryDto;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.reach.AppWay;
import com.jizza.engine.api.tool.ToolProvider;
import com.jizza.engine.api.util.Json;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Organization mode, phase 5: how a member's agent did its part of a Job. When the agent hands a
 * stage back, the tools it ran since the stage started are read from the person's own audit log
 * (written by the Capability Registry, not by the agent, so it can't be made up), and each tool that
 * reaches an outside app is named with its way in: MCP connector, API connector or RPA agent. The
 * Job keeps the summary as an {@code apps_reached} event; arguments and results are never copied.
 */
@Component
public class JobEvidence {

  private static final Logger log = LoggerFactory.getLogger(JobEvidence.class);
  static final String EVENT = "apps_reached";
  private static final int MAX_ENTRIES = 2000;

  /** One app reached, by one way, and how many calls went through. */
  public record Reached(String app, String method, int calls) {}

  private final AuditLog audit;
  private final ObjectProvider<ToolProvider> providers;

  public JobEvidence(AuditLog audit, ObjectProvider<ToolProvider> providers) {
    this.audit = audit;
    this.providers = providers;
  }

  /** The apps the agent reached through tools that succeeded between [since] and now. */
  public List<Reached> reached(UUID userId, UUID agentId, Instant since) {
    if (userId == null || agentId == null || since == null) return List.of();
    Map<String, Integer> calls = new LinkedHashMap<>();
    try {
      for (AuditEntryDto e : audit.between(userId, since, Instant.now().plusSeconds(1), MAX_ENTRIES)) {
        if (e.actorType() != ActorType.AGENT || !agentId.equals(e.actorId())) continue;
        if (!"tool.result.ok".equals(e.action()) || e.target() == null) continue;
        calls.merge(e.target(), 1, Integer::sum);
      }
      if (calls.isEmpty()) return List.of();
      Map<String, AppWay> ways = new HashMap<>();
      providers.orderedStream().forEach(p -> {
        try {
          ways.putAll(p.appWays(agentId, calls.keySet()));
        } catch (RuntimeException ex) {
          log.debug("A tool provider could not say which apps its tools reach", ex);
        }
      });
      return summarize(calls, ways);
    } catch (RuntimeException e) {
      log.warn("Could not work out which apps an agent reached for a Job", e);
      return List.of();
    }
  }

  /** Calls per tool and each tool's way, as one line per app and way, most used first. */
  static List<Reached> summarize(Map<String, Integer> calls, Map<String, AppWay> ways) {
    Map<String, int[]> grouped = new LinkedHashMap<>();
    Map<String, String[]> names = new HashMap<>();
    calls.forEach((tool, n) -> {
      AppWay way = ways.get(tool);
      if (way == null) return;
      String key = way.appKey() + "|" + way.method().name();
      grouped.computeIfAbsent(key, k -> new int[1])[0] += n;
      names.putIfAbsent(key, new String[] {way.appName(), way.method().label()});
    });
    List<Reached> out = new ArrayList<>();
    grouped.forEach((k, n) -> out.add(new Reached(names.get(k)[0], names.get(k)[1], n[0])));
    out.sort((a, b) -> Integer.compare(b.calls(), a.calls()));
    return out;
  }

  /** The event payload. */
  static ObjectNode payload(String agentName, List<Reached> reached) {
    ObjectNode p = Json.obj();
    if (agentName != null) p.put("agent", agentName);
    ArrayNode apps = p.putArray("apps");
    reached.forEach(r -> apps.addObject().put("app", r.app()).put("method", r.method()).put("calls", r.calls()));
    return p;
  }
}
