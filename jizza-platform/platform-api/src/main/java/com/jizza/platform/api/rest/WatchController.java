package com.jizza.platform.api.rest;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.api.util.RequiresPermission;
import com.jizza.engine.api.watch.Watches;
import com.jizza.engine.security.session.CurrentUser;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** G29: watches on an agent, and the decisions they made with their reasons. */
@RestController
@AuthenticatedOnly
@RequestMapping("/api/watches")
public class WatchController {

  private final Watches watches;

  public WatchController(Watches watches) {
    this.watches = watches;
  }

  @RequiresPermission(Permissions.AGENT_VIEW)
  @GetMapping
  public List<Watches.Watch> list() {
    return watches.list(CurrentUser.userId());
  }

  @RequiresPermission(Permissions.AGENT_MODIFY)
  @PostMapping
  public Watches.Watch create(@RequestBody Watches.Settings input) {
    return watches.create(CurrentUser.userId(), input);
  }

  @RequiresPermission(Permissions.AGENT_MODIFY)
  @PatchMapping("/{id}")
  public Watches.Watch update(@PathVariable UUID id, @RequestBody Watches.Settings input) {
    return watches.update(CurrentUser.userId(), id, input);
  }

  @RequiresPermission(Permissions.AGENT_MODIFY)
  @DeleteMapping("/{id}")
  public void delete(@PathVariable UUID id) {
    watches.delete(CurrentUser.userId(), id);
  }

  /** Newest first; all watches when {@code watchId} is left out. */
  @RequiresPermission(Permissions.AGENT_VIEW)
  @GetMapping("/decisions")
  public List<Watches.Decision> decisions(@RequestParam(required = false) UUID watchId,
                                          @RequestParam(defaultValue = "50") int limit) {
    return watches.decisions(CurrentUser.userId(), watchId, limit);
  }

  /** Judges a sample item now, as if the check had found it. This acts for real, like a found item. */
  @RequiresPermission(Permissions.AGENT_MODIFY)
  @PostMapping("/{id}/try")
  public Watches.Decision tryItem(@PathVariable UUID id, @RequestBody JsonNode item) {
    return watches.tryItem(CurrentUser.userId(), id, item);
  }
}
