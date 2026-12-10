package com.jizza.engine.api.reach;

import java.util.Map;
import java.util.UUID;

/** Keeps the pins behind {@link ReachPins}: one per person and app. */
public interface ReachPinStore extends ReachPins {

  Map<String, Pin> pins(UUID userId);

  void pin(UUID userId, String appKey, Pin pin);

  void clear(UUID userId, String appKey);
}
