package com.jizza.platform.api.jobs;

import com.jizza.platform.usecase.organization.BlueprintRepeatUseCase;
import com.jizza.platform.usecase.organization.OrgClockService;
import com.jizza.platform.usecase.organization.OrgImportUseCase;
import com.jizza.platform.usecase.organization.OrgSeatChangeUseCase;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Organization Blueprints' clock job (spec 5.6, 5.7): every minute, while the switch is on, sends the reminders,
 * past-due and escalation notices whose time has come and the queue's unclaimed notice, once per attempt; and applies the start and the end of out-of-office dates.
 * It reads only stage runs whose next notice time has passed, and does nothing while the switch is off
 * (the bean does not exist then).
 */
@Component
@ConditionalOnProperty(name = "jizza.org-blueprints.enabled", havingValue = "true")
public class OrgClockJob {

  private static final Logger log = LoggerFactory.getLogger(OrgClockJob.class);

  private final OrgClockService clocks;
  private final OrgSeatChangeUseCase seatChanges;
  private final BlueprintRepeatUseCase repeats;
  private final OrgImportUseCase imports;

  public OrgClockJob(OrgClockService clocks, OrgSeatChangeUseCase seatChanges, BlueprintRepeatUseCase repeats,
                     OrgImportUseCase imports) {
    this.imports = imports;
    this.clocks = clocks;
    this.seatChanges = seatChanges;
    this.repeats = repeats;
  }

  @Scheduled(cron = "0 * * * * *")
  @SchedulerLock(name = "jizza-org-clocks", lockAtMostFor = "PT10M", lockAtLeastFor = "PT20S")
  public void run() {
    try {
      imports.resumeAll();
      int sent = clocks.tick();
      if (sent > 0) log.info("Organization clock job sent {} notices", sent);
      int away = seatChanges.tickAway(clocks.now(), null);
      if (away > 0) log.info("Organization clock job applied {} out-of-office changes", away);
      int posted = repeats.tick(clocks.now(), null);
      if (posted > 0) log.info("Organization clock job posted {} repeating jobs", posted);
    } catch (RuntimeException e) {
      log.warn("Organization clock job failed", e);
    }
  }
}
