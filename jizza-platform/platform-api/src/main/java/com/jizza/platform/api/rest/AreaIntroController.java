package com.jizza.platform.api.rest;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.intro.AreaIntroStore;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.security.session.CurrentUser;
import java.util.Map;
import java.util.Set;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * First-run intro slides on the agent areas (Health, Portfolio, Work): which ones the signed-in
 * person finished or skipped. {@code PUT} with status "done" or "skipped" records it; an empty
 * status forgets it, so the intro shows again while the area is empty.
 */
@RestController
@AuthenticatedOnly
@RequestMapping("/api/me/intros")
public class AreaIntroController {

  static final Set<String> AREAS = Set.of("health", "finance", "professional");
  private static final Set<String> STATUSES = Set.of("done", "skipped");

  private final AreaIntroStore store;

  public AreaIntroController(AreaIntroStore store) {
    this.store = store;
  }

  @GetMapping
  public Map<String, String> marks() {
    return store.marks(CurrentUser.userId());
  }

  @PutMapping("/{area}")
  public Map<String, String> mark(@PathVariable String area, @RequestBody JsonNode body) {
    if (!AREAS.contains(area)) throw new ValidationException("Unknown area " + area + ".");
    if (body == null || !body.isObject() || !body.path("status").isTextual()) {
      throw new ValidationException("Send {\"status\": \"done\"}, \"skipped\" or \"\".");
    }
    String status = body.get("status").asText();
    if (status.isEmpty()) {
      store.clear(CurrentUser.userId(), area);
    } else if (STATUSES.contains(status)) {
      store.mark(CurrentUser.userId(), area, status);
    } else {
      throw new ValidationException("Status must be done, skipped or empty.");
    }
    return store.marks(CurrentUser.userId());
  }
}
