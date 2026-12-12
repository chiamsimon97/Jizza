package com.jizza.engine.scheduler.config;

import com.jizza.engine.api.enums.CatchUpPolicy;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "jizza.scheduler")
public class SchedulerProperties {

  /** The Charter's home zone; every task carries its own, this is only the default. */
  private String defaultTimezone = "Asia/Kolkata";

  private CatchUpPolicy defaultCatchUpPolicy = CatchUpPolicy.RUN_ONCE;

  /** How often the dispatcher looks for due work. */
  private Duration pollInterval = Duration.ofSeconds(20);

  /** A run that started longer ago than this is presumed dead and is reclaimed on boot. */
  private Duration staleRunAfter = Duration.ofMinutes(30);

  /** How long an unattended task waits for a permission answer before giving up for this run. */
  private Duration permissionWait = Duration.ofMinutes(2);

  private boolean enabled = true;

  /** The shortest gap allowed between two runs of a recurring task. */
  private Duration minInterval = Duration.ofMinutes(1);

  /** How many scheduled tasks run at the same time on this server. 0 runs them one by one inside the poll. */
  private int dispatchThreads = 4;

  /** How many of one person's scheduled tasks run at the same time. */
  private int maxRunningPerUser = 2;

  /** How many recurring tasks one person may have active at once. */
  private int maxActiveRecurringPerUser = 200;

  /** Whether an agent running a scheduled task may itself schedule more tasks. Off: it may not. */
  private boolean allowAgentSchedulingInRuns = false;

  public boolean isAllowAgentSchedulingInRuns() { return allowAgentSchedulingInRuns; }
  public void setAllowAgentSchedulingInRuns(boolean v) { this.allowAgentSchedulingInRuns = v; }

  public String getDefaultTimezone() { return defaultTimezone; }
  public void setDefaultTimezone(String v) { this.defaultTimezone = v; }
  public CatchUpPolicy getDefaultCatchUpPolicy() { return defaultCatchUpPolicy; }
  public void setDefaultCatchUpPolicy(CatchUpPolicy v) { this.defaultCatchUpPolicy = v; }
  public Duration getPollInterval() { return pollInterval; }
  public void setPollInterval(Duration v) { this.pollInterval = v; }
  public Duration getStaleRunAfter() { return staleRunAfter; }
  public void setStaleRunAfter(Duration v) { this.staleRunAfter = v; }
  public Duration getPermissionWait() { return permissionWait; }
  public void setPermissionWait(Duration v) { this.permissionWait = v; }
  public boolean isEnabled() { return enabled; }
  public void setEnabled(boolean v) { this.enabled = v; }
  public int getDispatchThreads() { return dispatchThreads; }
  public void setDispatchThreads(int v) { this.dispatchThreads = v; }
  public int getMaxRunningPerUser() { return maxRunningPerUser; }
  public void setMaxRunningPerUser(int v) { this.maxRunningPerUser = v; }
  public Duration getMinInterval() { return minInterval; }
  public void setMinInterval(Duration v) { this.minInterval = v; }
  public int getMaxActiveRecurringPerUser() { return maxActiveRecurringPerUser; }
  public void setMaxActiveRecurringPerUser(int v) { this.maxActiveRecurringPerUser = v; }
}
