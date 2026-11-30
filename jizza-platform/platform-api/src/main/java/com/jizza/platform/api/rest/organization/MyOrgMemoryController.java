package com.jizza.platform.api.rest.organization;

import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.security.session.CurrentUser;
import com.jizza.platform.usecase.organization.OrgMemoryUseCase;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Whose memory is whose (spec 2.12): for each shared account the caller belongs to, its two agent
 * switches and how many of the caller's own memories came from it. Never the memories themselves,
 * and never anyone else's.
 */
@RestController
@AuthenticatedOnly
@RequestMapping("/api/me/org-memory")
@ConditionalOnProperty(name = "jizza.org-blueprints.enabled", havingValue = "true")
public class MyOrgMemoryController {

  private final OrgMemoryUseCase memory;

  public MyOrgMemoryController(OrgMemoryUseCase memory) {
    this.memory = memory;
  }

  @GetMapping
  public OrgMemoryUseCase.OrgMemory mine() {
    return memory.mine(CurrentUser.userId());
  }

  @PostMapping("/{workspaceId}/forget")
  public OrgMemoryUseCase.Forgotten forget(@PathVariable UUID workspaceId) {
    return memory.forget(CurrentUser.userId(), workspaceId);
  }
}
