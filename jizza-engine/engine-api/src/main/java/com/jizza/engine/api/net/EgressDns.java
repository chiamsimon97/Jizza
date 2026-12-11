package com.jizza.engine.api.net;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Closes the gap between checking a host and connecting to it (DNS rebinding).
 *
 * <p>A check resolves a host name and looks at the addresses; the HTTP client then resolves the
 * same name again when it connects. A hostile DNS server can answer the first lookup with a public
 * address and the second with {@code 169.254.169.254} or {@code 127.0.0.1}. Once a host has passed
 * a check it is remembered here with the rule it passed, and {@link EgressDnsResolverProvider}, the
 * JVM's name resolver, applies that same rule to every later lookup of the name. The address a
 * connection uses is therefore always one that passed the rule, however the DNS answer changes.
 *
 * <p>Names never checked (the database, the mail server, anything the owner configured) are not
 * touched: their lookups go straight to the system resolver.
 */
public final class EgressDns {

  private EgressDns() {}

  /** The rule a remembered host's addresses must keep meeting. */
  public enum Rule {
    /** Only public internet addresses: connectors, HTTP steps, MCP servers added in the app. */
    PUBLIC_ONLY(SpecialAddresses::isPublic),
    /** Local and private addresses are fine, but never link-local or metadata: a local AI server. */
    NOT_METADATA(a -> !SpecialAddresses.isNeverAllowed(a));

    private final Predicate<InetAddress> allows;

    Rule(Predicate<InetAddress> allows) { this.allows = allows; }

    public boolean allows(InetAddress address) { return allows.test(address); }
  }

  /** Enough for every host a busy server talks to; the oldest unused ones drop out first. */
  static final int MAX_HOSTS = 10_000;

  private static final Map<String, Rule> HOSTS = new LinkedHashMap<>(256, 0.75f, true) {
    @Override
    protected boolean removeEldestEntry(Map.Entry<String, Rule> eldest) {
      return size() > MAX_HOSTS;
    }
  };

  private static volatile boolean resolverActive;

  /**
   * Remembers that {@code host} passed {@code rule}, so every later lookup of it must pass it too.
   * A host remembered under both rules keeps the stricter one.
   */
  public static void remember(String host, Rule rule) {
    String key = normalise(host);
    if (key == null || rule == null || isLiteral(key)) return;
    synchronized (HOSTS) {
      Rule before = HOSTS.get(key);
      HOSTS.put(key, before == Rule.PUBLIC_ONLY ? before : rule);
    }
  }

  /** The rule a host was remembered with, or null when it was never checked. */
  public static Rule ruleFor(String host) {
    String key = normalise(host);
    if (key == null) return null;
    synchronized (HOSTS) {
      return HOSTS.get(key);
    }
  }

  /** Forgets every remembered host; for tests. */
  static void clear() {
    synchronized (HOSTS) {
      HOSTS.clear();
    }
  }

  /**
   * True once the JVM resolves names through {@link EgressDnsResolverProvider}. When false (the
   * service file was not found), lookups are only checked when a request starts.
   */
  public static boolean resolverActive() { return resolverActive; }

  static void markResolverActive() { resolverActive = true; }

  /**
   * Applies the remembered rule to a fresh answer for {@code host}. Every address must pass, just
   * as at the first check; otherwise the lookup fails as if the name did not resolve.
   */
  static List<InetAddress> filter(String host, List<InetAddress> answer) throws UnknownHostException {
    Rule rule = ruleFor(host);
    if (rule == null) return answer;
    for (InetAddress address : answer) {
      if (!rule.allows(address)) {
        throw new UnknownHostException(host + ": refused, it now resolves to the non-public address "
            + address.getHostAddress());
      }
    }
    return answer;
  }

  private static String normalise(String host) {
    if (host == null) return null;
    String h = host.trim().toLowerCase(Locale.ROOT);
    while (h.endsWith(".")) h = h.substring(0, h.length() - 1);
    return h.isEmpty() ? null : h;
  }

  /** An address written as numbers is never looked up, so there is nothing to remember. */
  private static boolean isLiteral(String host) {
    return host.startsWith("[") || host.indexOf(':') >= 0 || host.matches("[0-9.]+");
  }
}
