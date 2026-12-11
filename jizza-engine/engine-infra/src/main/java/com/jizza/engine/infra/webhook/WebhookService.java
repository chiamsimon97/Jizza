package com.jizza.engine.infra.webhook;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.crypto.EncryptionService;
import com.jizza.engine.api.dto.WebhookSubscriptionDto;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.webhook.WebhookRegistry;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workflow.WorkflowEngine;
import com.jizza.engine.api.workflow.WorkflowRegistry;
import com.jizza.engine.persistence.entity.InboundEventEntity;
import com.jizza.engine.persistence.entity.WebhookSubscriptionEntity;
import com.jizza.engine.persistence.repository.InboundEventRepository;
import com.jizza.engine.persistence.repository.WebhookSubscriptionRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Verified inbound webhooks feeding the event/webhook workflow trigger (R44).
 *
 * <p>Two layers of authentication, because this is the one endpoint reachable without a session:
 * an unguessable per-subscription token in the path, and -- where the connector declares one -- an
 * HMAC signature over the raw body, compared in constant time. An unverified delivery is recorded
 * and dropped rather than triggering anything.
 *
 * <p>{@code receive} stays engine-side in full: it is the security mechanism, and its own audit
 * entries ({@code webhook.received}/{@code webhook.rejected}) have no caller to move them behind.
 * {@code subscribe}/{@code unsubscribe} have no such requirement -- only {@code WebhookController}
 * calls them -- so their audit logging and the ownership check that was missing from
 * {@code unsubscribe} both live in {@code WebhookUseCase} instead.
 */
@Service
public class WebhookService implements WebhookRegistry {

  private static final Logger log = LoggerFactory.getLogger(WebhookService.class);

  private final WebhookSubscriptionRepository subscriptions;
  private final InboundEventRepository events;
  private final EncryptionService encryption;
  private final ObjectProvider<WorkflowEngine> workflowEngine;
  private final AuditLog audit;
  private final ObjectProvider<WorkflowRegistry> workflowRegistry;
  private final SecureRandom random = new SecureRandom();

  public WebhookService(WebhookSubscriptionRepository subscriptions, InboundEventRepository events,
                        EncryptionService encryption, ObjectProvider<WorkflowEngine> workflowEngine,
                        AuditLog audit, ObjectProvider<WorkflowRegistry> workflowRegistry) {
    this.workflowRegistry = workflowRegistry;
    this.subscriptions = subscriptions;
    this.events = events;
    this.workflowEngine = workflowEngine;
    this.encryption = encryption;
    this.audit = audit;
  }

  @Override
  @Transactional
  public WebhookSubscriptionDto subscribe(UUID userId, UUID connectionId, UUID workflowId,
                                          JsonNode verifyConfig) {
    byte[] bytes = new byte[32];
    random.nextBytes(bytes);

    WebhookSubscriptionEntity entity = new WebhookSubscriptionEntity();
    entity.setUserId(userId);
    entity.setConnectionId(connectionId);
    entity.setWorkflowId(workflowId);
    entity.setEndpointToken(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
    entity.setVerifyConfig(verifyConfig);
    entity.setEnabled(true);
    subscriptions.save(entity);
    return toDto(entity);
  }

  @Override
  @Transactional(readOnly = true)
  public List<WebhookSubscriptionDto> list(UUID userId) {
    return subscriptions.findByUserId(userId).stream().map(WebhookService::toDto).toList();
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<WebhookSubscriptionDto> find(UUID subscriptionId) {
    return subscriptions.findById(subscriptionId).map(WebhookService::toDto);
  }

  @Override
  @Transactional
  public void unsubscribe(UUID subscriptionId) {
    subscriptions.findById(subscriptionId).ifPresent(entity -> {
      entity.setEnabled(false);
      subscriptions.save(entity);
    });
  }

  /**
   * @param rawBody the body exactly as received; a signature is over the bytes, so it cannot be
   *                recomputed from a re-serialized object
   */
  @Override
  @Transactional
  public Delivery receive(String endpointToken, String rawBody, Map<String, String> headers) {
    WebhookSubscriptionEntity subscription = subscriptions.findByEndpointToken(endpointToken)
        .orElseThrow(() -> new NotFoundException("Webhook endpoint", endpointToken));
    if (!Boolean.TRUE.equals(subscription.getEnabled())) {
      return new Delivery(false, "This endpoint is disabled", null);
    }

    boolean verified = verify(subscription, rawBody, headers);

    InboundEventEntity event = new InboundEventEntity();
    event.setSubscriptionId(subscription.getId());
    event.setPayload(safeJson(rawBody));
    event.setVerified(verified);
    events.save(event);

    if (!verified) {
      log.warn("Rejected an unverified delivery on webhook {}", subscription.getId());
      audit.record(subscription.getUserId(), ActorType.SYSTEM, null, "webhook.rejected",
          subscription.getId().toString(), null);
      return new Delivery(false, "Signature verification failed", null);
    }

    audit.record(subscription.getUserId(), ActorType.SYSTEM, null, "webhook.received",
        subscription.getId().toString(),
        Json.obj().put("eventId", event.getId().toString()));

    if (subscription.getWorkflowId() == null) {
      return new Delivery(true, "Recorded; no workflow is attached to this endpoint", null);
    }
    WorkflowEngine engine = workflowEngine.getIfAvailable();
    if (engine == null) {
      return new Delivery(true, "Recorded; the workflow engine is unavailable", null);
    }

    // The endpoint runs its workflow as the workflow's owner, so it must be the subscriber's own,
    // and it runs the workflow's current version: a subscription cannot pick an older one.
    WorkflowRegistry registry = workflowRegistry.getIfAvailable();
    var workflow = registry == null ? null : registry.find(subscription.getWorkflowId())
        .filter(w -> subscription.getUserId().equals(w.userId())).orElse(null);
    if (workflow == null) {
      log.warn("Webhook {} points at a workflow its owner does not own; not started",
          subscription.getId());
      return new Delivery(true, "Recorded; the attached workflow is not available", null);
    }
    var run = engine.start(workflow.id(), workflow.version(),
        Json.obj().set("event", event.getPayload()), "webhook:" + subscription.getId());
    return new Delivery(true, "Accepted", run.id());
  }

  /**
   * Verifies against the connector's declared config, for example
   * {@code {"type":"hmac_sha256","header":"X-Signature","secret":"...","prefix":"sha256="}}.
   * With no config the path token alone is the credential.
   */
  private boolean verify(WebhookSubscriptionEntity subscription, String rawBody,
                         Map<String, String> headers) {
    JsonNode config = subscription.getVerifyConfig();
    if (config == null || config.isNull() || !config.hasNonNull("type")) return true;

    String type = config.path("type").asText().toLowerCase(Locale.ROOT);
    if (!"hmac_sha256".equals(type)) {
      log.warn("Unsupported webhook verification type '{}'; refusing the delivery", type);
      return false;
    }

    String headerName = config.path("header").asText("X-Signature").toLowerCase(Locale.ROOT);
    String provided = headers.getOrDefault(headerName, null);
    if (provided == null) return false;

    String secret = config.hasNonNull("secretEncrypted")
        ? encryption.decryptString(Base64.getDecoder().decode(config.get("secretEncrypted").asText()))
        : config.path("secret").asText(null);
    if (secret == null) return false;

    String expected = config.path("prefix").asText("") + hmacHex(secret, rawBody);
    return constantTimeEquals(expected, provided.trim());
  }

  private String hmacHex(String secret, String body) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      byte[] digest = mac.doFinal(body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8));
      StringBuilder hex = new StringBuilder(digest.length * 2);
      for (byte b : digest) hex.append(String.format("%02x", b));
      return hex.toString();
    } catch (Exception e) {
      throw new IllegalStateException("HMAC-SHA256 unavailable", e);
    }
  }

  private boolean constantTimeEquals(String a, String b) {
    return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8),
        b.getBytes(StandardCharsets.UTF_8));
  }

  private static WebhookSubscriptionDto toDto(WebhookSubscriptionEntity e) {
    return new WebhookSubscriptionDto(e.getId(), e.getUserId(), e.getConnectionId(),
        e.getWorkflowId(), e.getEndpointToken(), Boolean.TRUE.equals(e.getEnabled()));
  }

  /** A webhook body is untrusted; store it as JSON where possible and as text otherwise. */
  private JsonNode safeJson(String rawBody) {
    try {
      return rawBody == null || rawBody.isBlank() ? Json.obj() : Json.read(rawBody);
    } catch (RuntimeException e) {
      return Json.obj().put("raw", rawBody);
    }
  }
}
