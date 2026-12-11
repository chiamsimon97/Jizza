package com.jizza.platform.api.rest;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.channel.Channels;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.api.util.PublicEndpoint;
import com.jizza.engine.security.session.CurrentUser;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** G36/G38/G40: Settings › Channels, Away mode, and the Telegram webhook. */
@RestController
public class ChannelController {

  public record ChoiceInput(String choice) {}

  public record AwayInput(Instant from, Instant until) {}

  public record StartInput(String kind) {}

  private final Channels channels;

  public ChannelController(Channels channels) {
    this.channels = channels;
  }

  @AuthenticatedOnly
  @GetMapping("/api/channels/status")
  public List<Channels.Status> status() {
    return channels.status();
  }

  @AuthenticatedOnly
  @GetMapping("/api/channels")
  public List<Channels.Link> list() {
    return channels.list(CurrentUser.userId());
  }

  @AuthenticatedOnly
  @PostMapping("/api/channels")
  public Channels.Pending start(@RequestBody StartInput input) {
    return channels.startLink(CurrentUser.userId(), input == null || input.kind() == null ? "telegram" : input.kind());
  }

  @AuthenticatedOnly
  @PatchMapping("/api/channels/{id}")
  public Channels.Link choose(@PathVariable UUID id, @RequestBody ChoiceInput input) {
    return channels.setChoice(CurrentUser.userId(), id, input == null ? null : input.choice());
  }

  @AuthenticatedOnly
  @DeleteMapping("/api/channels/{id}")
  public void unlink(@PathVariable UUID id) {
    channels.unlink(CurrentUser.userId(), id);
  }

  @AuthenticatedOnly
  @GetMapping("/api/me/away")
  public Channels.Away away() {
    return channels.away(CurrentUser.userId());
  }

  /** Both empty turns Away mode off. */
  @AuthenticatedOnly
  @PutMapping("/api/me/away")
  public Channels.Away setAway(@RequestBody AwayInput input) {
    return channels.setAway(CurrentUser.userId(), input == null ? null : input.from(),
        input == null ? null : input.until());
  }

  /**
   * Telegram's webhook, when the server has a public address and JIZZA_TELEGRAM_WEBHOOK_SECRET is
   * set (Telegram sends it back in a header). Without it, the server polls Telegram instead.
   */
  @PublicEndpoint
  @PostMapping("/api/webhooks/telegram")
  public ResponseEntity<Void> telegram(
      @RequestHeader(value = "X-Telegram-Bot-Api-Secret-Token", required = false) String secret,
      @RequestBody(required = false) JsonNode update) {
    if (!channels.webhookSecretMatches("telegram", secret)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    channels.receive("telegram", update);
    return ResponseEntity.ok().build();
  }
}
