package com.jizza.engine.api.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.UUID;

/**
 * Told about the new items a "When something new arrives" check found (G27), after the baseline.
 * Watches (G29) listen here; workflows that chose the check are started by the check itself.
 */
public interface NewItemListener {

  void onNewItems(UUID userId, UUID triggerId, String app, List<JsonNode> items);
}
