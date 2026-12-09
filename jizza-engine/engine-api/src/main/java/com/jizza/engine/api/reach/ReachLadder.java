package com.jizza.engine.api.reach;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** The order of an app's ways: a pinned way first, then MCP, API, RPA. */
public final class ReachLadder {

  private ReachLadder() {}

  public static List<ReachMethod> order(java.util.Collection<ReachMethod> available, ReachPins.Pin pin) {
    List<ReachMethod> out = new ArrayList<>(new java.util.TreeSet<>(available));
    out.sort(Comparator.comparingInt(ReachMethod::rank));
    if (pin != null && out.remove(pin.method())) {
      if (pin.only()) return List.of(pin.method());
      out.add(0, pin.method());
    }
    return out;
  }
}
