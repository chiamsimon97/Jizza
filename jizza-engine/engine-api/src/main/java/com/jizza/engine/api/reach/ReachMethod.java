package com.jizza.engine.api.reach;

/**
 * A way Jizza reaches an application, in the order it tries them (the reach ladder): an MCP
 * server's tool first, then an API connector's action, then an RPA agent that works the app's own
 * screens (the browser extension, the Windows, Mac or phone agent).
 */
public enum ReachMethod {
  MCP,
  API,
  RPA;

  /** The ladder's rank: lower is tried first. */
  public int rank() {
    return ordinal();
  }

  /** The words people see for it. */
  public String label() {
    return switch (this) {
      case MCP -> "MCP connector";
      case API -> "API connector";
      case RPA -> "RPA agent";
    };
  }
}
