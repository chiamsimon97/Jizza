package com.jizza.platform.api.jobs;

import com.jizza.platform.usecase.cato.reminders.CatoReminderService;
import java.time.Instant;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Cato's jobs (spec 5.6), in India time and only while {@code jizza.professional.enabled} is on:
 * {@code jizza-cato-daily} at 08:30 (one grouped reminder per account) and
 * {@code jizza-cato-brag} on Fridays at 17:30 (the "anything to log?" prompt, for accounts that
 * turned it on). Both are safe to run twice. The log holds counts only.
 */
@Component
@ConditionalOnProperty(name = "jizza.professional.enabled", havingValue = "true")
public class CatoJobs {

  private static final Logger log = LoggerFactory.getLogger(CatoJobs.class);

  private final CatoReminderService reminders;

  public CatoJobs(CatoReminderService reminders) {
    this.reminders = reminders;
  }

  @Scheduled(cron = "0 30 8 * * *", zone = "Asia/Kolkata")
  @SchedulerLock(name = "jizza-cato-daily", lockAtMostFor = "PT1H", lockAtLeastFor = "PT1M")
  public void daily() {
    var run = reminders.daily(Instant.now());
    if (run.items() > 0) log.info("Cato reminders: {} accounts, {} notified, {} items", run.accounts(), run.notified(), run.items());
  }

  @Scheduled(cron = "0 30 17 * * FRI", zone = "Asia/Kolkata")
  @SchedulerLock(name = "jizza-cato-brag", lockAtMostFor = "PT1H", lockAtLeastFor = "PT1M")
  public void bragPrompt() {
    int sent = reminders.weeklyBragPrompt(Instant.now());
    if (sent > 0) log.info("Cato weekly prompt sent to {} accounts", sent);
  }
}
