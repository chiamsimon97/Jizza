package com.jizza.engine.agents.registry;

import com.jizza.engine.api.reach.AppWay;
import com.jizza.engine.api.reach.ReachLadder;
import com.jizza.engine.api.reach.ReachMethod;
import com.jizza.engine.api.reach.ReachPins;
import com.jizza.engine.api.tool.ToolProvider;
import com.jizza.engine.api.tool.ToolSpec;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The reach ladder at the point where an agent's tools are offered. When an app can be reached more
 * than one way (an MCP server and an API connector for the same app, say), each of its tools is told
 * its place: the earlier way is tried first, a later one only for what the earlier has no tool for.
 * A person's pin moves a way to the front; an exclusive pin withholds the app's other ways.
 *
 * <p>It never adds a tool and never widens access: it can only reword a description or withhold a
 * tool the agent was already offered. Guardrails still judge every call at run time.
 */
final class ReachOrdering {

  private static final Logger log = LoggerFactory.getLogger(ReachOrdering.class);

  private ReachOrdering() {}

  static List<ToolSpec> apply(UUID agentId, UUID ownerId, List<ToolSpec> visible,
                              Map<String, ToolProvider> owner, ReachPins pins) {
    Map<String, AppWay> ways;
    try {
      ways = waysOf(agentId, visible, owner);
    } catch (RuntimeException e) {
      // The ladder is guidance: a failure here must never cost the agent its tools.
      log.warn("Reach ladder skipped for agent {}", agentId, e);
      return visible;
    }
    if (ways.isEmpty()) return visible;

    Map<String, Set<ReachMethod>> methodsByApp = new LinkedHashMap<>();
    Map<String, String> nameByApp = new LinkedHashMap<>();
    ways.values().forEach(w -> {
      methodsByApp.computeIfAbsent(w.appKey(), k -> EnumSet.noneOf(ReachMethod.class)).add(w.method());
      nameByApp.putIfAbsent(w.appKey(), w.appName());
    });

    Map<String, List<ReachMethod>> orderByApp = new LinkedHashMap<>();
    for (var entry : methodsByApp.entrySet()) {
      ReachPins.Pin pin = null;
      if (pins != null && ownerId != null) {
        try {
          pin = pins.pinFor(ownerId, entry.getKey()).orElse(null);
        } catch (RuntimeException e) {
          log.warn("Reach pin lookup failed for {}", entry.getKey(), e);
        }
      }
      orderByApp.put(entry.getKey(), ReachLadder.order(entry.getValue(), pin));
    }

    List<ToolSpec> out = new ArrayList<>(visible.size());
    for (ToolSpec spec : visible) {
      AppWay way = ways.get(spec.name());
      if (way == null) {
        out.add(spec);
        continue;
      }
      List<ReachMethod> order = orderByApp.get(way.appKey());
      int place = order.indexOf(way.method());
      if (place < 0) continue; // withheld by an exclusive pin
      if (methodsByApp.get(way.appKey()).size() < 2 || order.size() < 2) {
        out.add(spec);
        continue;
      }
      out.add(new ToolSpec(spec.name(), note(spec.description(), nameByApp.get(way.appKey()), way.method(),
          place, order), spec.inputSchema(), spec.sideEffecting(), spec.deferrable()));
    }
    return out;
  }

  static String note(String description, String app, ReachMethod method, int place, List<ReachMethod> order) {
    String text;
    if (place == 0) {
      text = "[Way 1 of " + order.size() + " into " + app + " (" + method.label()
          + "): use this way first for " + app + ".]";
    } else {
      text = "[Way " + (place + 1) + " of " + order.size() + " into " + app + " (" + method.label()
          + "): use only when the " + order.get(0).label() + " way has no tool for the job.]";
    }
    return (description == null || description.isBlank()) ? text : description + " " + text;
  }

  private static Map<String, AppWay> waysOf(UUID agentId, List<ToolSpec> visible,
                                            Map<String, ToolProvider> owner) {
    Map<ToolProvider, List<String>> byProvider = new IdentityHashMap<>();
    for (ToolSpec spec : visible) {
      ToolProvider provider = owner.get(spec.name());
      if (provider != null) byProvider.computeIfAbsent(provider, p -> new ArrayList<>()).add(spec.name());
    }
    Map<String, AppWay> out = new LinkedHashMap<>();
    byProvider.forEach((provider, names) -> out.putAll(provider.appWays(agentId, names)));
    return out;
  }
}
