package com.jizza.engine.api.dto;

import java.util.UUID;

/**
 * An inbound webhook endpoint bound to a connection and, optionally, a workflow to trigger (R44).
 *
 * @param signed false for an older endpoint that accepts deliveries without a signature
 */
public record WebhookSubscriptionDto(UUID id, UUID userId, UUID connectionId, UUID workflowId,
                                     String endpointToken, boolean enabled, boolean signed) {

  public WebhookSubscriptionDto(UUID id, UUID userId, UUID connectionId, UUID workflowId,
                                String endpointToken, boolean enabled) {
    this(id, userId, connectionId, workflowId, endpointToken, enabled, true);
  }
}
