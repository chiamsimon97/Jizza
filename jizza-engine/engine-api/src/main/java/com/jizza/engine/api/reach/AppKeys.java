package com.jizza.engine.api.reach;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * Turns a web address or a name into one key per application, so the ways into the same app line
 * up: {@code https://mcp.kite.trade/mcp}, {@code https://api.kite.trade} and a recording that starts
 * on {@code https://kite.zerodha.com} are not all the same key (Zerodha runs two domains), but
 * {@code mcp.}, {@code api.} and {@code www.} hosts of one domain are.
 */
public final class AppKeys {

  private AppKeys() {}

  /** Hosts in front of an app's own domain that say nothing about which app it is. */
  private static final Set<String> SERVICE_LABELS = Set.of(
      "www", "api", "apis", "mcp", "app", "apps", "web", "m", "mobile", "my", "secure", "login",
      "auth", "accounts", "rest", "graph", "developer", "developers");

  /** Second-level labels under a country code, where the app's name is one label further in. */
  private static final Set<String> SECOND_LEVEL = Set.of(
      "co", "com", "net", "org", "gov", "ac", "edu", "ltd", "plc", "nic", "res", "gen", "firm", "ind");

  /** Words in a name that describe the way in rather than the app. */
  private static final Set<String> WAY_WORDS = Set.of(
      "mcp", "api", "server", "connector", "connection", "integration", "app", "rest", "the");

  /** The app's key, or null when there is nothing to make one from. */
  public static String of(String urlOrName) {
    if (urlOrName == null || urlOrName.isBlank()) return null;
    String text = urlOrName.strip();
    String host = host(text);
    if (host != null) return fromHost(host);
    // A web address with no usable host (a bare IP, localhost) names no app.
    if (text.contains("://")) return null;
    return fromName(text);
  }

  /** A readable name for a key: "kite.trade" → "Kite", "google-sheets" → "Google Sheets". */
  public static String label(String key) {
    if (key == null || key.isBlank()) return "";
    String first = key.contains(".") ? key.substring(0, key.indexOf('.')) : key;
    StringBuilder out = new StringBuilder();
    for (String part : first.split("-")) {
      if (part.isEmpty()) continue;
      if (out.length() > 0) out.append(' ');
      out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
    }
    return out.toString();
  }

  private static String host(String text) {
    String candidate = text;
    if (!candidate.contains("://")) {
      // A bare domain such as "zoho.com/crm"; a plain name has no dot or has spaces.
      if (candidate.contains(" ") || !candidate.contains(".")) return null;
      candidate = "https://" + candidate;
    }
    try {
      String host = URI.create(candidate).getHost();
      if (host == null || !host.contains(".")) return null;
      if (host.chars().allMatch(c -> Character.isDigit(c) || c == '.')) return null;
      return host.toLowerCase(Locale.ROOT);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private static String fromHost(String host) {
    String[] labels = host.split("\\.");
    int keep = 2;
    if (labels.length >= 3 && labels[labels.length - 1].length() == 2
        && SECOND_LEVEL.contains(labels[labels.length - 2])) {
      keep = 3;
    }
    int start = Math.max(0, labels.length - keep);
    // Drop service hosts in front (api., mcp., www.) but never the domain itself.
    StringBuilder out = new StringBuilder();
    for (int i = start; i < labels.length; i++) {
      if (out.length() > 0) out.append('.');
      out.append(labels[i]);
    }
    String key = out.toString();
    return SERVICE_LABELS.contains(labels[start]) && labels.length - start > 2
        ? key.substring(key.indexOf('.') + 1) : key;
  }

  private static String fromName(String name) {
    String[] words = name.toLowerCase(Locale.ROOT).split("[^a-z0-9]+");
    StringBuilder out = new StringBuilder();
    for (String w : words) {
      if (w.isEmpty() || WAY_WORDS.contains(w)) continue;
      if (out.length() > 0) out.append('-');
      out.append(w);
    }
    return out.length() == 0 ? null : out.toString();
  }
}
