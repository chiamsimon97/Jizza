package com.jizza.platform.api.jobs;

import com.jizza.platform.usecase.organization.OrgClockService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Organization Blueprints' clock job (spec 5.6): every minute, while the switch is on, sends the reminders,
 * past-due and escalation notices whose time has come and the queue's unclaimed notice, once per attempt.
 * It reads only stage runs whose next notice time has passed, and does nothing while the switch is off
 * (the bean does not exist then).
 */
@Component
@ConditionalOnProperty(name = "jizza.org-blueprints.enabled", havingValue = "true")
public class OrgClockJob {

  private static final Logger log = LoggerFactory.getLogger(OrgClockJob.class);

  private final OrgClockService clocks;

  public OrgClockJob(OrgClockService clocks) {
    this.clocks = clocks;
  }

  @Scheduled(cron = "0 * * * * *")
  @SchedulerLock(name = "jizza-org-clocks", lockAtMostFor = "PT10M", lockAtLeastFor = "PT20S")
  public void run() {
    try {
      int sent = clocks.tick();
      if (sent > 0) log.info("Organization clock job sent {} notices", sent);
    } catch (RuntimeException e) {
      log.warn("Organization clock job failed", e);
    }
  }
}
