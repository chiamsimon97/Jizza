package com.jizza.platform.usecase.organization;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.dto.NotificationDto;
import com.jizza.engine.api.event.PermissionAnswered;
import com.jizza.engine.api.notification.NotificationBus;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * A gate answered from the inbox or a phone (spec 06, Notifications: "Approve / Send back on a gate can be answered from
 * the phone"). The answer is the gate's decision, made as the person who answered, exactly as on the job page: a decline
 * needs a reason and sends the job back to the gate's first send-back target.
 *
 * <p>It runs inside the answer's own transaction, so when the job refuses the decision (the gate moved on, the person no
 * longer holds it) the item stays unanswered and the person is told why.
 */
@Component
public class OrgGateAnswers {

  private final ObjectProvider<NotificationBus> bus;
  private final JobUseCase jobs;

  public OrgGateAnswers(ObjectProvider<NotificationBus> bus, JobUseCase jobs) {
    this.bus = bus;
    this.jobs = jobs;
  }

  @EventListener
  public void onAnswered(PermissionAnswered event) {
    NotificationBus notifications = bus.getIfAvailable();
    if (notifications == null || event.notificationId() == null) return;
    NotificationDto item = notifications.get(event.notificationId());
    Gate gate = gateOf(item == null ? null : item.context());
    if (gate == null) return;
    jobs.decide(new Access(event.userId(), gate.workspaceId()), gate.jobId(), gate.stageRunId(),
        event.approved() ? "approved" : "declined", item.responseNote(), null);
  }

  record Gate(UUID workspaceId, UUID jobId, UUID stageRunId) {}

  /** The job and gate an item stands for; null for any other item. */
  static Gate gateOf(JsonNode context) {
    if (context == null || !"org_job".equals(context.path("kind").asText(null)) || !context.path("gate").asBoolean(false)) {
      return null;
    }
    try {
      return new Gate(UUID.fromString(context.path("workspaceId").asText()), UUID.fromString(context.path("jobId").asText()),
          UUID.fromString(context.path("stageRunId").asText()));
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}
