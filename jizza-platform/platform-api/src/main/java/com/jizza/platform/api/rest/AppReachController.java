package com.jizza.platform.api.rest;

import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.reach.ReachMethod;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.security.session.CurrentUser;
import com.jizza.platform.usecase.organization.OrgLendUseCase;
import com.jizza.platform.usecase.reach.AppReachUseCase;
import java.util.List;
import java.util.Locale;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The reach ladder (Organization mode, phase 1): the apps the signed-in person's agents can reach,
 * each with its ways in (MCP server, API connector, recording) and the order Jizza tries them. A pin
 * puts one way first, or makes it the only way.
 */
@RestController
@AuthenticatedOnly
@RequestMapping("/api/apps")
public class AppReachController {

  public record PinInput(String method, Boolean only) {}

  private final AppReachUseCase reach;
  private final OrgLendUseCase lends;

  public AppReachController(AppReachUseCase reach, OrgLendUseCase lends) {
    this.reach = reach;
    this.lends = lends;
  }

  /** Connections the person's organizations lend them, for their Jobs there (Organization mode). */
  @GetMapping("/lent")
  public List<OrgLendUseCase.LentToMe> lent() {
    return lends.lentToMe(CurrentUser.userId());
  }

  /** Which of the person's own agents may use one app their organization lends them. */
  @PutMapping("/lent/agents")
  public OrgLendUseCase.LentToMe chooseAgents(@RequestBody OrgLendUseCase.AgentsRequest input) {
    return lends.chooseAgents(CurrentUser.userId(), input);
  }

  @GetMapping
  public AppReachUseCase.Inventory list() {
    return reach.list(CurrentUser.userId());
  }

  @PutMapping("/{key}/pin")
  public AppReachUseCase.App pin(@PathVariable String key, @RequestBody PinInput input) {
    if (input == null || input.method() == null) throw new ValidationException("Choose MCP, API or RPA.");
    ReachMethod method;
    try {
      method = ReachMethod.valueOf(input.method().strip().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      throw new ValidationException("Choose MCP, API or RPA.");
    }
    return reach.pin(CurrentUser.userId(), key, method, Boolean.TRUE.equals(input.only()));
  }

  @DeleteMapping("/{key}/pin")
  public AppReachUseCase.Inventory clear(@PathVariable String key) {
    reach.clear(CurrentUser.userId(), key);
    return reach.list(CurrentUser.userId());
  }
}
