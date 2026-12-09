package com.jizza.engine.api.reach;

import java.util.List;
import java.util.UUID;

/**
 * Everything a person has that reaches an outside app: MCP servers, API connectors, saved
 * recordings, and the RPA agents (browser extension, Windows, Mac, phone) paired to them.
 */
public interface AppInventory {

  /**
   * One way into an app.
   *
   * @param kind    {@code mcp}, {@code api} or {@code recording}
   * @param ref     the server, connector or recording id
   * @param name    the person's name for it
   * @param address its web address, when it has one (an MCP or API URL, a recording's start page)
   * @param ready   connected and switched on (an MCP server or connector), or saved (a recording)
   * @param count   how many tools, actions or steps it offers
   * @param runRef  for a recording, the workflow that replays it; null otherwise
   */
  record Source(String kind, String ref, String name, String address, boolean ready, int count,
                String runRef) {}

  /** A paired RPA agent: {@code platform} is browser, windows, macos, linux, android or ios. */
  record RpaAgent(String id, String name, String platform, boolean online) {}

  List<Source> sources(UUID userId);

  List<RpaAgent> rpaAgents(UUID userId);
}
