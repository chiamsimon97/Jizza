package com.jizza.engine.api.blueprint;

import java.util.Locale;

/** The eight steps of a blueprint graph (spec 2.6). */
public enum NodeKind {
  START, STAGE, SIDE_BY_SIDE, WAIT_FOR_ALL, CHOOSE_PATH, GATE, NOTIFY, HAND_BACK;

  public String json() { return name().toLowerCase(Locale.ROOT); }

  public static NodeKind of(String json) {
    try {
      return valueOf(json.toUpperCase(Locale.ROOT));
    } catch (RuntimeException e) {
      return null;
    }
  }

  /** A step where a person works or decides. */
  public boolean human() { return this == STAGE || this == GATE; }
}
