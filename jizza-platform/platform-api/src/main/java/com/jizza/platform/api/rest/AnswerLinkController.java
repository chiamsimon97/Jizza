package com.jizza.platform.api.rest;

import com.jizza.engine.api.notification.NotificationBus;
import com.jizza.engine.api.util.PublicEndpoint;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The link in a reminder email (G37). Known only by the item's id and the link's one-time secret,
 * it shows who is waiting and lets the person decline without signing in. It never shows what the
 * item says, and it cannot approve: approving happens in the app, signed in.
 */
@RestController
public class AnswerLinkController {

  private final NotificationBus bus;

  public AnswerLinkController(NotificationBus bus) {
    this.bus = bus;
  }

  @PublicEndpoint
  @GetMapping("/api/public/answer-links/{id}")
  public NotificationBus.EmailLinkView view(@PathVariable UUID id, @RequestParam("t") String secret) {
    return bus.emailLink(id, secret);
  }

  public record DeclineBody(@Size(max = 512) String t, @Size(max = 2000) String reason) {}

  @PublicEndpoint
  @PostMapping("/api/public/answer-links/{id}/decline")
  public NotificationBus.EmailLinkView decline(@PathVariable UUID id, @Valid @RequestBody DeclineBody body) {
    return bus.declineByEmailLink(id, body.t(), body.reason());
  }
}
