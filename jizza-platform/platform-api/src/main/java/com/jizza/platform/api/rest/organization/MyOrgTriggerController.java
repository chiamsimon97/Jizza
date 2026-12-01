package com.jizza.platform.api.rest.organization;

import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.api.dto.WorkflowDto;
import com.jizza.engine.security.session.CurrentUser;
import com.jizza.platform.usecase.organization.JobTriggerStarter;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Sets "a job reaches me" as the start of one of the caller's own workflows. */
@RestController
@AuthenticatedOnly
@RequestMapping("/api/me/org-work/workflow-trigger")
@ConditionalOnProperty(name = "jizza.org-blueprints.enabled", havingValue = "true")
public class MyOrgTriggerController {

  /** All null takes the trigger off; the blueprint and stage only narrow it. */
  public record SetOrgTrigger(UUID organizationId, UUID blueprintId, String stage) {}

  private final JobTriggerStarter trigger;

  public MyOrgTriggerController(JobTriggerStarter trigger) {
    this.trigger = trigger;
  }

  @PutMapping("/{workflowId}")
  public WorkflowDto set(@PathVariable UUID workflowId, @RequestBody SetOrgTrigger body) {
    return trigger.setTrigger(CurrentUser.userId(), workflowId, body.organizationId(), body.blueprintId(), body.stage());
  }
}
