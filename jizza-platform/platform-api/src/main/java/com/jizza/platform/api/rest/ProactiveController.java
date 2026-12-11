package com.jizza.platform.api.rest;

import com.jizza.engine.api.notification.Proactive;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.security.session.CurrentUser;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** G33 and G26: the person's morning brief and check-ins. */
@RestController
@AuthenticatedOnly
@RequestMapping("/api/me/proactive")
public class ProactiveController {

  private final Proactive proactive;

  public ProactiveController(Proactive proactive) {
    this.proactive = proactive;
  }

  @GetMapping
  public Proactive.Settings settings() {
    return proactive.settings(CurrentUser.userId());
  }

  @PutMapping
  public Proactive.Settings update(@RequestBody Proactive.Change change) {
    return proactive.update(CurrentUser.userId(), change);
  }

  /** Sends the brief now; {@code notificationId} is null when there was nothing to put in it. */
  @PostMapping("/brief")
  public Map<String, Object> sendBrief() {
    UUID id = proactive.sendBrief(CurrentUser.userId());
    return java.util.Collections.singletonMap("notificationId", id);
  }

  @PostMapping("/check-in")
  public Proactive.CheckIn checkIn() {
    return proactive.checkIn(CurrentUser.userId());
  }
}
