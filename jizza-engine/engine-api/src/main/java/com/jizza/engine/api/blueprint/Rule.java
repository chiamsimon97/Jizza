package com.jizza.engine.api.blueprint;

import java.util.Locale;

/** How a stage's target becomes a person (spec 2.8). Always deterministic; never a model. */
public enum Rule {
  SEAT_HOLDER, HEAD_OF_UNIT, TEAM_QUEUE, ROUND_ROBIN, LEAST_BUSY;

  public String json() { return name().toLowerCase(Locale.ROOT); }

  public static Rule of(String json) {
    try {
      return valueOf(json.toUpperCase(Locale.ROOT));
    } catch (RuntimeException e) {
      return null;
    }
  }

  /** The rules that pick among the people of a unit. */
  public boolean unitRule() { return this != SEAT_HOLDER; }
}
