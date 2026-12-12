package com.jizza.engine.infra.webhook;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.crypto.EncryptionService;
import com.jizza.engine.api.dto.WebhookSubscriptionDto;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.RateLimitedException;
import com.jizza.engine.api.error.ValidationException;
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
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Verified inbound webhooks feeding the event/webhook workflow trigger (R44).
 *
 * <p>Two layers of authentication, because this is the one endpoint reachable without a session:
 * an unguessable per-subscription token in the path, and -- where the connector declares one -- an
 * HMAC signature over the raw body, compared in constant time. An unverified delivery is dropped
 * without storing its body, and each endpoint takes a limited number of deliveries per minute.
 *
 * <p>Where the provider sends a timestamp (a {@code timestampHeader}, or the Stripe-style
 * {@code t=...,v1=...} header with {@code "format":"stripe"}), the timestamp is signed with the body,
 * must be within five minutes of now, and the same signature is accepted only once, so a captured
 * delivery cannot be replayed. Signing secrets are encrypted when the endpoint is created.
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

  /** How far a signed timestamp may be from now, either way. */
  static final long TIMESTAMP_TOLERANCE_SECONDS = 300;

  private final int perEndpointPerMinute;
  private final Map<UUID, Deque<Long>> recentDeliveries = new ConcurrentHashMap<>();
  /** Signatures already accepted inside the timestamp window, with when they stop mattering. */
  private final Map<String, Long> seenSignatures = new ConcurrentHashMap<>();
  private Clock clock = Clock.systemUTC();
  private boolean allowUnsignedNew;

  public WebhookService(WebhookSubscriptionRepository subscriptions, InboundEventRepository events,
                        EncryptionService encryption, ObjectProvider<WorkflowEngine> workflowEngine,
                        AuditLog audit, ObjectProvider<WorkflowRegistry> workflowRegistry) {
    this(subscriptions, events, encryption, workflowEngine, audit, workflowRegistry, 120);
  }

  @Autowired
  public WebhookService(WebhookSubscriptionRepository subscriptions, InboundEventRepository events,
                        EncryptionService encryption, ObjectProvider<WorkflowEngine> workflowEngine,
                        AuditLog audit, ObjectProvider<WorkflowRegistry> workflowRegistry,
                        @Value("${jizza.webhooks.per-endpoint-per-minute:120}") int perEndpointPerMinute) {
    this.perEndpointPerMinute = perEndpointPerMinute;
    this.workflowRegistry = workflowRegistry;
    this.subscriptions = subscriptions;
    this.events = events;
    this.workflowEngine = workflowEngine;
    this.encryption = encryption;
    this.audit = audit;
  }

  /**
   * Whether a new endpoint may be created without a signing secret. Off by default: the URL alone
   * is then the only credential. Endpoints created before this rule keep working, shown as
   * unsigned.
   */
  @Value("${jizza.webhooks.allow-unsigned-new:false}")
  public void setAllowUnsignedNew(boolean allowUnsignedNew) {
    this.allowUnsignedNew = allowUnsignedNew;
  }

  /** For tests: the clock that signed timestamps are checked against. */
  void setClock(Clock clock) {
    this.clock = clock;
  }

  @Override
  @Transactional
  public WebhookSubscriptionDto subscribe(UUID userId, UUID connectionId, UUID workflowId,
                                          JsonNode verifyConfig) {
    if (!allowUnsignedNew && !signed(verifyConfig)) {
      throw new ValidationException("A new webhook endpoint needs a signing secret, for example "
          + "{\"type\":\"hmac_sha256\",\"header\":\"X-Signature\",\"secret\":\"...\"}, so "
          + "that only the service you connect can send to it");
    }
    byte[] bytes = new byte[32];
    random.nextBytes(bytes);

    WebhookSubscriptionEntity entity = new WebhookSubscriptionEntity();
    entity.setUserId(userId);
    entity.setConnectionId(connectionId);
    entity.setWorkflowId(workflowId);
    entity.setEndpointToken(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
    entity.setVerifyConfig(sealSecret(verifyConfig));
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

    throttle(subscription.getId());
    // A secret saved in plain text before secrets were sealed is sealed now, on first use.
    JsonNode sealed = sealSecret(subscription.getVerifyConfig());
    if (sealed != subscription.getVerifyConfig()) {
      subscription.setVerifyConfig(sealed);
      subscriptions.save(subscription);
    }

    boolean verified = verify(subscription, rawBody, headers);

    // A delivery that fails the check is not stored: anyone holding the URL could otherwise fill
    // the table with bodies of their choosing. The audit entry is enough to see it happened.
    if (!verified) {
      log.warn("Rejected an unverified delivery on webhook {}", subscription.getId());
      audit.record(subscription.getUserId(), ActorType.SYSTEM, null, "webhook.rejected",
          subscription.getId().toString(), null);
      return new Delivery(false, "Signature verification failed", null);
    }

    InboundEventEntity event = new InboundEventEntity();
    event.setSubscriptionId(subscription.getId());
    event.setPayload(safeJson(rawBody));
    event.setVerified(true);
    events.save(event);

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
   * Add {@code "timestampHeader":"X-Timestamp"} when the provider sends one: the signature is then
   * over {@code timestamp + "." + body}. {@code "format":"stripe"} reads both from a
   * {@code t=...,v1=...} header. With no config the path token alone is the credential.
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

    boolean stripe = "stripe".equalsIgnoreCase(config.path("format").asText(""));
    String headerName = config.path("header").asText(stripe ? "Stripe-Signature" : "X-Signature")
        .toLowerCase(Locale.ROOT);
    String provided = headers.getOrDefault(headerName, null);
    if (provided == null) return false;

    String secret = config.hasNonNull("secretEncrypted")
        ? encryption.decryptString(Base64.getDecoder().decode(config.get("secretEncrypted").asText()))
        : config.path("secret").asText(null);
    if (secret == null) return false;

    String timestamp = null;
    if (stripe) {
      String signature = null;
      for (String part : provided.split(",")) {
        String[] kv = part.trim().split("=", 2);
        if (kv.length != 2) continue;
        if ("t".equals(kv[0])) timestamp = kv[1];
        else if ("v1".equals(kv[0]) && signature == null) signature = kv[1];
      }
      if (timestamp == null || signature == null) return false;
      provided = signature;
    } else if (config.hasNonNull("timestampHeader")) {
      timestamp = headers.getOrDefault(
          config.get("timestampHeader").asText().toLowerCase(Locale.ROOT), null);
      if (timestamp == null) return false;
    }

    String signed = rawBody == null ? "" : rawBody;
    if (timestamp != null) {
      if (!freshTimestamp(timestamp)) return false;
      signed = timestamp.trim() + "." + signed;
    }

    String expected = (stripe ? "" : config.path("prefix").asText("")) + hmacHex(secret, signed);
    if (!constantTimeEquals(expected, provided.trim())) return false;
    // Inside the window, the same signed delivery is accepted once only.
    return timestamp == null || firstSighting(subscription.getId(), expected);
  }

  private boolean freshTimestamp(String timestamp) {
    try {
      long ts = Long.parseLong(timestamp.trim());
      return Math.abs(clock.instant().getEpochSecond() - ts) <= TIMESTAMP_TOLERANCE_SECONDS;
    } catch (NumberFormatException e) {
      return false;
    }
  }

  private boolean firstSighting(UUID subscriptionId, String signature) {
    long now = clock.millis();
    if (seenSignatures.size() > 50_000) seenSignatures.values().removeIf(until -> until < now);
    long until = now + 2 * TIMESTAMP_TOLERANCE_SECONDS * 1000;
    Long previous = seenSignatures.putIfAbsent(subscriptionId + ":" + signature, until);
    return previous == null || previous < now && seenSignatures.replace(
        subscriptionId + ":" + signature, previous, until);
  }

  /** A generous per-endpoint limit, so one leaked URL cannot start runs without end. */
  private void throttle(UUID subscriptionId) {
    long now = clock.millis();
    if (recentDeliveries.size() > 10_000) recentDeliveries.clear();
    Deque<Long> times = recentDeliveries.computeIfAbsent(subscriptionId, k -> new ArrayDeque<>());
    synchronized (times) {
      while (!times.isEmpty() && now - times.peekFirst() > 60_000) times.pollFirst();
      if (times.size() >= perEndpointPerMinute) {
        throw new RateLimitedException("Too many deliveries to this webhook just now; slow down");
      }
      times.addLast(now);
    }
  }

  /** A config that checks a signature with a secret of its own. */
  static boolean signed(JsonNode config) {
    return config != null && "hmac_sha256".equalsIgnoreCase(config.path("type").asText(""))
        && (config.hasNonNull("secretEncrypted")
            || !config.path("secret").asText("").isBlank());
  }

  /** The signing secret is kept encrypted; the plain value never reaches the database. */
  private JsonNode sealSecret(JsonNode verifyConfig) {
    if (!(verifyConfig instanceof ObjectNode o) || !o.hasNonNull("secret")) return verifyConfig;
    ObjectNode sealed = o.deepCopy();
    sealed.put("secretEncrypted", Base64.getEncoder()
        .encodeToString(encryption.encryptString(o.get("secret").asText())));
    sealed.remove("secret");
    return sealed;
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
        e.getWorkflowId(), e.getEndpointToken(), Boolean.TRUE.equals(e.getEnabled()),
        signed(e.getVerifyConfig()));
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
