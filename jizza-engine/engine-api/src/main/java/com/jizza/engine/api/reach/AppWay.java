package com.jizza.engine.api.reach;

/**
 * Which application a tool reaches, and by which way. {@code appKey} is the app's stable key (see
 * {@link AppKeys}), so an MCP server, an API connector and a recording on the same site meet under
 * one app.
 */
public record AppWay(String appKey, String appName, ReachMethod method) {

  public AppWay {
    if (appKey == null || appKey.isBlank()) throw new IllegalArgumentException("appKey");
    if (method == null) throw new IllegalArgumentException("method");
    if (appName == null || appName.isBlank()) appName = appKey;
  }

  /** The way for an app named by a web address or a plain name; null when neither names one. */
  public static AppWay of(String urlOrName, String fallbackName, ReachMethod method) {
    String key = AppKeys.of(urlOrName);
    if (key == null) key = AppKeys.of(fallbackName);
    if (key == null) return null;
    String name = fallbackName == null || fallbackName.isBlank() ? AppKeys.label(key) : fallbackName.strip();
    return new AppWay(key, name, method);
  }
}
