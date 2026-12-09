package com.jizza.engine.api.reach;

import java.util.Optional;
import java.util.UUID;

/**
 * The ways a person pinned for an app. Without a pin Jizza follows the ladder (MCP, then API, then
 * RPA). A pin moves one way to the front; an exclusive pin also withholds the app's other ways from
 * the person's agents.
 */
public interface ReachPins {

  record Pin(ReachMethod method, boolean only) {}

  Optional<Pin> pinFor(UUID userId, String appKey);
}
