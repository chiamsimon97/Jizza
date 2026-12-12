package com.jizza.engine.infra.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.crypto.EncryptionService;
import com.jizza.engine.api.dto.RunDto;
import com.jizza.engine.api.enums.RunStatus;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workflow.WorkflowEngine;
import com.jizza.engine.persistence.entity.InboundEventEntity;
import com.jizza.engine.persistence.entity.WebhookSubscriptionEntity;
import com.jizza.engine.persistence.repository.InboundEventRepository;
import com.jizza.engine.persistence.repository.WebhookSubscriptionRepository;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class WebhookServiceTest {

  private static final String SECRET = "shared-webhook-secret";

  private final UUID userId = UUID.randomUUID();
  private final UUID workflowId = UUID.randomUUID();
  private final List<WebhookSubscriptionEntity> subscriptionRows = new ArrayList<>();
  private final List<InboundEventEntity> eventRows = new ArrayList<>();

  private WorkflowEngine engine;
  private WebhookService service;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    WebhookSubscriptionRepository subscriptions = mock(WebhookSubscriptionRepository.class);
    when(subscriptions.save(any())).thenAnswer(inv -> {
      WebhookSubscriptionEntity s = inv.getArgument(0);
      if (s.getId() == null) s.setId(UUID.randomUUID());
      subscriptionRows.removeIf(r -> r.getId().equals(s.getId()));
      subscriptionRows.add(s);
      return s;
    });
    when(subscriptions.findByEndpointToken(any())).thenAnswer(inv -> subscriptionRows.stream()
        .filter(s -> s.getEndpointToken().equals(inv.getArgument(0))).findFirst());
    when(subscriptions.findByUserId(any())).thenAnswer(inv -> subscriptionRows.stream()
        .filter(s -> s.getUserId().equals(inv.getArgument(0))).toList());
    when(subscriptions.findById(any())).thenAnswer(inv -> subscriptionRows.stream()
        .filter(s -> s.getId().equals(inv.getArgument(0))).findFirst());

    InboundEventRepository events = mock(InboundEventRepository.class);
    when(events.save(any())).thenAnswer(inv -> {
      InboundEventEntity e = inv.getArgument(0);
      if (e.getId() == null) e.setId(UUID.randomUUID());
      eventRows.add(e);
      return e;
    });

    engine = mock(WorkflowEngine.class);
    when(engine.start(any(), org.mockito.ArgumentMatchers.anyInt(), any(), any()))
        .thenAnswer(inv -> new RunDto(UUID.randomUUID(), userId, inv.getArgument(0), 1, "webhook",
            RunStatus.DONE, null, null, Instant.now(), Instant.now(), List.of()));
    ObjectProvider<WorkflowEngine> engineProvider = mock(ObjectProvider.class);
    when(engineProvider.getIfAvailable()).thenReturn(engine);

    EncryptionService encryption = new EncryptionService() {
      @Override public byte[] encrypt(byte[] plain) { return plain; }
      @Override public byte[] decrypt(byte[] ct) { return ct; }
    };

    com.jizza.engine.api.dto.WorkflowDto owned = mock(com.jizza.engine.api.dto.WorkflowDto.class);
    when(owned.id()).thenReturn(workflowId);
    when(owned.userId()).thenReturn(userId);
    when(owned.version()).thenReturn(3);
    registry = mock(com.jizza.engine.api.workflow.WorkflowRegistry.class);
    when(registry.find(workflowId)).thenReturn(java.util.Optional.of(owned));
    ObjectProvider<com.jizza.engine.api.workflow.WorkflowRegistry> registryProvider = mock(ObjectProvider.class);
    when(registryProvider.getIfAvailable()).thenReturn(registry);

    service = new WebhookService(subscriptions, events, encryption, engineProvider,
        mock(AuditLog.class), registryProvider);
    // Most cases here are about delivery, so they may use endpoints without a secret, as older
    // endpoints do; the rule for new ones is tested on its own below.
    service.setAllowUnsignedNew(true);
  }

  @Test
  void aNewEndpointNeedsASigningSecret() {
    service.setAllowUnsignedNew(false);

    org.assertj.core.api.Assertions.assertThatThrownBy(() ->
        service.subscribe(userId, null, workflowId, null))
        .isInstanceOf(com.jizza.engine.api.error.ValidationException.class)
        .hasMessageContaining("signing secret");
    org.assertj.core.api.Assertions.assertThatThrownBy(() ->
        service.subscribe(userId, null, workflowId, Json.obj().put("type", "hmac_sha256")))
        .isInstanceOf(com.jizza.engine.api.error.ValidationException.class);
    assertThat(subscribeSigned().signed()).isTrue();
  }

  @Test
  void anOlderUnsignedEndpointKeepsWorkingAndIsFlaggedUnsigned() {
    var old = service.subscribe(userId, null, workflowId, null);
    service.setAllowUnsignedNew(false);

    assertThat(service.receive(old.endpointToken(), "{}", Map.of()).accepted()).isTrue();
    assertThat(service.list(userId)).singleElement()
        .satisfies(e -> assertThat(e.signed()).isFalse());
  }

  @Test
  void aSecretSavedInPlainTextIsSealedOnItsNextDelivery() {
    var subscription = subscribeSigned();
    // As a row saved before secrets were sealed.
    subscriptionRows.get(0).setVerifyConfig(Json.obj().put("type", "hmac_sha256")
        .put("header", "X-Signature").put("secret", SECRET).put("prefix", "sha256="));
    String body = "{\"id\":1}";

    assertThat(service.receive(subscription.endpointToken(), body,
        Map.of("x-signature", sign(body))).accepted()).isTrue();

    var stored = subscriptionRows.get(0).getVerifyConfig();
    assertThat(stored.has("secret")).isFalse();
    assertThat(stored.hasNonNull("secretEncrypted")).isTrue();
  }

  private com.jizza.engine.api.workflow.WorkflowRegistry registry;

  @Test
  void aDeliveryRunsTheCurrentVersionNotOneTheSubscriptionNames() {
    var subscription = service.subscribe(userId, null, workflowId, Json.obj().put("version", 1));

    service.receive(subscription.endpointToken(), "{}", Map.of());

    verify(engine).start(org.mockito.ArgumentMatchers.eq(workflowId),
        org.mockito.ArgumentMatchers.eq(3), any(), any());
  }

  @Test
  void aSubscriptionOnSomeoneElsesWorkflowNeverStartsIt() {
    UUID foreign = UUID.randomUUID();
    com.jizza.engine.api.dto.WorkflowDto theirs = mock(com.jizza.engine.api.dto.WorkflowDto.class);
    when(theirs.id()).thenReturn(foreign);
    when(theirs.userId()).thenReturn(UUID.randomUUID());
    when(registry.find(foreign)).thenReturn(java.util.Optional.of(theirs));
    var subscription = service.subscribe(userId, null, foreign, null);

    var delivery = service.receive(subscription.endpointToken(), "{}", Map.of());

    assertThat(delivery.runId()).isNull();
    verify(engine, never()).start(any(), org.mockito.ArgumentMatchers.anyInt(), any(), any());
  }

  private String sign(String body) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      byte[] digest = mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
      StringBuilder hex = new StringBuilder();
      for (byte b : digest) hex.append(String.format("%02x", b));
      return "sha256=" + hex;
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private com.jizza.engine.api.dto.WebhookSubscriptionDto subscribeSigned() {
    return service.subscribe(userId, UUID.randomUUID(), workflowId,
        Json.obj().put("type", "hmac_sha256").put("header", "X-Signature")
            .put("secret", SECRET).put("prefix", "sha256="));
  }

  @Test
  void mintsAnUnguessableEndpointToken() {
    var first = service.subscribe(userId, null, workflowId, null);
    var second = service.subscribe(userId, null, workflowId, null);

    assertThat(first.endpointToken()).isNotEqualTo(second.endpointToken())
        .hasSizeGreaterThanOrEqualTo(40).matches("[A-Za-z0-9_-]+");
  }

  @Test
  void aCorrectlySignedDeliveryFiresTheWorkflow() {
    var subscription = subscribeSigned();
    String body = "{\"event\":\"invoice.paid\",\"id\":\"inv_1\"}";

    var delivery = service.receive(subscription.endpointToken(), body,
        Map.of("x-signature", sign(body)));

    assertThat(delivery.accepted()).isTrue();
    assertThat(delivery.runId()).isNotNull();
    verify(engine).start(org.mockito.ArgumentMatchers.eq(workflowId),
        org.mockito.ArgumentMatchers.anyInt(), any(), org.mockito.ArgumentMatchers.startsWith("webhook:"));
  }

  @Test
  void aBadSignatureIsDroppedWithoutFiringOrStoringAnything() {
    var subscription = subscribeSigned();

    var delivery = service.receive(subscription.endpointToken(), "{\"event\":\"spoofed\"}",
        Map.of("x-signature", "sha256=deadbeef"));

    assertThat(delivery.accepted()).isFalse();
    assertThat(delivery.reason()).contains("Signature verification failed");
    verify(engine, never()).start(any(), org.mockito.ArgumentMatchers.anyInt(), any(), any());
    assertThat(eventRows).isEmpty();
  }

  @Test
  void theSigningSecretIsStoredEncryptedNotInPlainText() {
    subscribeSigned();

    var stored = subscriptionRows.get(0).getVerifyConfig();
    assertThat(stored.has("secret")).isFalse();
    assertThat(stored.path("secretEncrypted").asText()).isNotBlank()
        .doesNotContain(SECRET);
  }

  private com.jizza.engine.api.dto.WebhookSubscriptionDto subscribeTimestamped() {
    return service.subscribe(userId, UUID.randomUUID(), workflowId,
        Json.obj().put("type", "hmac_sha256").put("header", "X-Signature")
            .put("timestampHeader", "X-Timestamp").put("secret", SECRET).put("prefix", "sha256="));
  }

  private void clockAt(long epochSecond) {
    service.setClock(java.time.Clock.fixed(Instant.ofEpochSecond(epochSecond),
        java.time.ZoneOffset.UTC));
  }

  @Test
  void aTimestampedDeliveryInsideTheWindowIsAccepted() {
    clockAt(1_800_000_000L);
    var subscription = subscribeTimestamped();
    String body = "{\"id\":\"evt_1\"}";
    String ts = "1799999900";

    var delivery = service.receive(subscription.endpointToken(), body,
        Map.of("x-signature", sign(ts + "." + body), "x-timestamp", ts));

    assertThat(delivery.accepted()).isTrue();
  }

  @Test
  void aTimestampOlderThanFiveMinutesIsRefused() {
    clockAt(1_800_000_000L);
    var subscription = subscribeTimestamped();
    String body = "{\"id\":\"evt_1\"}";
    String ts = "1799999600";

    var delivery = service.receive(subscription.endpointToken(), body,
        Map.of("x-signature", sign(ts + "." + body), "x-timestamp", ts));

    assertThat(delivery.accepted()).isFalse();
  }

  @Test
  void aMissingTimestampIsRefusedWhenOneIsConfigured() {
    clockAt(1_800_000_000L);
    var subscription = subscribeTimestamped();
    String body = "{}";

    assertThat(service.receive(subscription.endpointToken(), body,
        Map.of("x-signature", sign(body))).accepted()).isFalse();
  }

  @Test
  void theSameSignedDeliveryIsAcceptedOnlyOnce() {
    clockAt(1_800_000_000L);
    var subscription = subscribeTimestamped();
    String body = "{\"id\":\"evt_1\"}";
    String ts = "1800000000";
    Map<String, String> headers = Map.of("x-signature", sign(ts + "." + body), "x-timestamp", ts);

    assertThat(service.receive(subscription.endpointToken(), body, headers).accepted()).isTrue();
    assertThat(service.receive(subscription.endpointToken(), body, headers).accepted()).isFalse();
  }

  @Test
  void aStripeStyleHeaderCarriesItsOwnTimestamp() {
    clockAt(1_800_000_000L);
    var subscription = service.subscribe(userId, UUID.randomUUID(), workflowId,
        Json.obj().put("type", "hmac_sha256").put("format", "stripe").put("secret", SECRET));
    String body = "{\"id\":\"evt_1\"}";
    String fresh = "1800000010";
    String stale = "1700000000";

    assertThat(service.receive(subscription.endpointToken(), body, Map.of("stripe-signature",
        "t=" + fresh + ",v1=" + sign(fresh + "." + body).substring(7))).accepted()).isTrue();
    assertThat(service.receive(subscription.endpointToken(), body, Map.of("stripe-signature",
        "t=" + stale + ",v1=" + sign(stale + "." + body).substring(7))).accepted()).isFalse();
  }

  @Test
  void eachEndpointTakesALimitedNumberOfDeliveriesPerMinute() {
    var subscription = service.subscribe(userId, null, null, null);
    for (int i = 0; i < 120; i++) {
      service.receive(subscription.endpointToken(), "{}", Map.of());
    }

    org.assertj.core.api.Assertions.assertThatThrownBy(() ->
        service.receive(subscription.endpointToken(), "{}", Map.of()))
        .isInstanceOf(com.jizza.engine.api.error.RateLimitedException.class);
  }

  @Test
  void aMissingSignatureHeaderIsRefused() {
    var subscription = subscribeSigned();
    assertThat(service.receive(subscription.endpointToken(), "{}", Map.of()).accepted()).isFalse();
  }

  @Test
  void aSignatureOverDifferentBytesIsRefused() {
    var subscription = subscribeSigned();
    String signature = sign("{\"amount\":1}");

    var delivery = service.receive(subscription.endpointToken(), "{\"amount\":100000}",
        Map.of("x-signature", signature));

    assertThat(delivery.accepted()).isFalse();
  }

  @Test
  void anUnsupportedVerificationTypeIsRefusedRatherThanWavedThrough() {
    var subscription = service.subscribe(userId, null, workflowId,
        Json.obj().put("type", "magic"));

    assertThat(service.receive(subscription.endpointToken(), "{}", Map.of()).accepted()).isFalse();
  }

  @Test
  void withNoVerificationConfiguredThePathTokenIsTheCredential() {
    var subscription = service.subscribe(userId, null, workflowId, null);

    var delivery = service.receive(subscription.endpointToken(), "{\"ok\":true}", Map.of());

    assertThat(delivery.accepted()).isTrue();
  }

  @Test
  void aDisabledEndpointAcceptsNothing() {
    var subscription = service.subscribe(userId, null, workflowId, null);
    service.unsubscribe(subscription.id());

    assertThat(service.receive(subscription.endpointToken(), "{}", Map.of()).accepted()).isFalse();
  }

  @Test
  void anUnparseableBodyIsStillRecordedRatherThanThrown() {
    var subscription = service.subscribe(userId, null, null, null);

    var delivery = service.receive(subscription.endpointToken(), "not json at all", Map.of());

    assertThat(delivery.accepted()).isTrue();
    assertThat(eventRows.get(0).getPayload().path("raw").asText()).isEqualTo("not json at all");
  }

  @Test
  void anUnknownEndpointIsNotFound() {
    org.assertj.core.api.Assertions.assertThatThrownBy(() ->
        service.receive("never-issued", "{}", Map.of()))
        .isInstanceOf(com.jizza.engine.api.error.NotFoundException.class);
  }
}
