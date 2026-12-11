package com.jizza.engine.api.autonomy;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * What a workflow's agent step may do, held for the thread running it (JZ-09). An agent step runs
 * an AI on run data that a stranger may have written (a webhook body, a form answer, a page), so
 * it is held to the tools the step lists and to the sites its workflow already uses:
 * <ul>
 *   <li>{@code tools}: the tool names the step may call ({@code prefix*} matches a family). Null
 *       when the step names none, which keeps an older step working with its agent's own tools.</li>
 *   <li>{@code sites}: hosts the step may open or fetch without asking (and their subdomains):
 *       those named on the step plus every site its workflow already points at. Anything else
 *       asks first.</li>
 * </ul>
 */
public final class AgentStepScope {

  public record Frame(List<String> tools, Set<String> sites) {

    /** True when the step lets its agent call {@code toolRef}. */
    public boolean allowsTool(String toolRef) {
      if (tools == null) return true;
      if (toolRef == null) return false;
      for (String t : tools) {
        if (t.endsWith("*") ? toolRef.startsWith(t.substring(0, t.length() - 1)) : t.equals(toolRef)) {
          return true;
        }
      }
      return false;
    }

    /** The web address a call would open or fetch, when it is to a site the step doesn't list. */
    public Optional<String> newSite(JsonNode args) {
      String host = hostOf(args);
      if (host == null) return Optional.empty();
      for (String site : sites) {
        if (host.equals(site) || host.endsWith("." + site)) return Optional.empty();
      }
      return Optional.of(host);
    }
  }

  private static final ThreadLocal<Frame> CURRENT = new ThreadLocal<>();

  private AgentStepScope() {}

  public static Frame current() {
    return CURRENT.get();
  }

  public static GuardrailScope.Handle open(Frame frame) {
    Frame previous = CURRENT.get();
    CURRENT.set(frame);
    return () -> {
      if (previous == null) CURRENT.remove();
      else CURRENT.set(previous);
    };
  }

  /** The host of a call's {@code url} (or {@code href}) argument, lower-cased; null when none. */
  static String hostOf(JsonNode args) {
    if (args == null) return null;
    for (String field : List.of("url", "href", "link")) {
      JsonNode v = args.path(field);
      if (!v.isTextual()) continue;
      String host = host(v.asText());
      if (host != null) return host;
    }
    return null;
  }

  /** The host of an http(s) address, or null. */
  public static String host(String address) {
    if (address == null) return null;
    try {
      URI uri = URI.create(address.strip());
      String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
      if (!scheme.equals("http") && !scheme.equals("https")) return null;
      return uri.getHost() == null ? null : uri.getHost().toLowerCase(Locale.ROOT);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}
