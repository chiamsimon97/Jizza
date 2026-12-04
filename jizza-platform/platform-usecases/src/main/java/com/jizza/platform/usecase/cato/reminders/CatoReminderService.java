package com.jizza.platform.usecase.cato.reminders;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.cato.CatoRecords;
import com.jizza.engine.api.enums.NotificationKind;
import com.jizza.engine.api.enums.NotificationPriority;
import com.jizza.engine.api.notification.NotificationBus;
import com.jizza.engine.api.notification.NotificationContext;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.cato.config.CatoConfigService;
import com.jizza.platform.usecase.cato.records.CatoTable;
import com.jizza.platform.usecase.cato.structure.CatoStructure;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cato's daily nudges (spec 5.6), one grouped notification per account and day: certificates
 * expiring within the set number of days, goals due a check-in, learning left untouched. Each item
 * is sent once (for a certificate, once per expiry date; for a goal, once per month; for a course,
 * once per quiet spell), recorded in cato_reminder_sent. Later phases add applications and contacts.
 */
@Service
public class CatoReminderService {

  private static final Logger log = LoggerFactory.getLogger(CatoReminderService.class);
  private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

  public record DailyRun(int accounts, int notified, int items) {}

  private record Item(String kind, UUID ref, String dueKey, String line) {}

  private final CatoRecords records;
  private final CatoConfigService config;
  private final NotificationBus bus;
  private final AgentDirectory agents;

  public CatoReminderService(CatoRecords records, CatoConfigService config, NotificationBus bus,
                             AgentDirectory agents) {
    this.records = records;
    this.config = config;
    this.bus = bus;
    this.agents = agents;
  }

  /** The daily run for every account with a Work record; safe to run twice in a day. */
  public DailyRun daily(Instant now) {
    LocalDate today = LocalDate.ofInstant(now, INDIA);
    int accounts = 0;
    int notified = 0;
    int items = 0;
    for (UUID user : records.ownersWithRecords()) {
      accounts++;
      try {
        int n = dailyFor(user, today);
        if (n > 0) {
          notified++;
          items += n;
        }
      } catch (RuntimeException e) {
        log.warn("Cato reminders failed for user {}: {}", user, e.getClass().getSimpleName());
      }
    }
    return new DailyRun(accounts, notified, items);
  }

  /** One account's reminders for the day; how many new items went out. */
  @Transactional
  public int dailyFor(UUID user, LocalDate today) {
    List<Item> due = new ArrayList<>();
    int certDays = config.number(user, "reminders.cert_expiry_days");
    for (ObjectNode c : records.list(CatoTable.CERTIFICATION.table, user, Map.of())) {
      if (!c.hasNonNull("expiresOn") || "lapsed".equals(c.path("status").asText())) continue;
      LocalDate exp = LocalDate.parse(c.get("expiresOn").asText());
      long days = ChronoUnit.DAYS.between(today, exp);
      if (days < 0 || days > certDays) continue;
      due.add(new Item("cert_expiry", id(c), exp.toString(),
          c.path("name").asText() + " expires on " + exp + " (in " + days + " days)"));
    }
    int checkinDays = config.number(user, "reminders.goal_checkin_days");
    List<ObjectNode> checkins = records.list(CatoTable.GOAL_CHECKIN.table, user, Map.of());
    for (ObjectNode g : records.list(CatoTable.GOAL.table, user, Map.of())) {
      if (!"active".equals(g.path("status").asText())) continue;
      LocalDate last = LocalDate.parse(g.path("createdAt").asText().substring(0, 10));
      for (ObjectNode ci : checkins) {
        if (!ci.path("goalId").asText().equals(g.path("id").asText())) continue;
        LocalDate d = LocalDate.parse(ci.path("onDate").asText());
        if (d.isAfter(last)) last = d;
      }
      if (ChronoUnit.DAYS.between(last, today) < checkinDays) continue;
      due.add(new Item("goal_checkin", id(g), today.toString().substring(0, 7),
          "How is \"" + g.path("title").asText() + "\" going? A check-in is due"));
    }
    int idleDays = config.number(user, "reminders.learning_idle_days");
    for (ObjectNode l : records.list(CatoTable.LEARNING.table, user, Map.of())) {
      if (!"doing".equals(l.path("status").asText())) continue;
      LocalDate touched = LocalDate.parse(l.path("updatedAt").asText().substring(0, 10));
      if (ChronoUnit.DAYS.between(touched, today) < idleDays) continue;
      due.add(new Item("learning_idle", id(l), touched.toString(),
          l.path("title").asText() + " hasn't moved since " + touched));
    }
    List<Item> fresh = due.stream().filter(i -> claim(user, i)).toList();
    if (fresh.isEmpty()) return 0;
    send(user, fresh, today);
    return fresh.size();
  }

  /** The Friday prompt for wins to log, for accounts that turned it on. */
  public int weeklyBragPrompt(Instant now) {
    LocalDate today = LocalDate.ofInstant(now, INDIA);
    int sent = 0;
    for (UUID user : records.ownersWithRecords()) {
      if (!config.flag(user, "brag.weekly_prompt")) continue;
      if (!claim(user, new Item("brag_prompt", user, today.toString(), ""))) continue;
      UUID cato = agents.byKey(user, CatoStructure.AGENT_KEY).map(a -> a.id()).orElse(null);
      bus.raise(NotificationKind.INFO, cato, new NotificationContext(user,
          "Anything you'd like to log from this week? Tell Cato and it goes into your achievements.",
          Json.obj().put("type", "cato_brag_prompt").put("url", "/career?view=projects"), null, null, null,
          Duration.ofDays(3), NotificationPriority.LOW));
      sent++;
    }
    return sent;
  }

  /** True when this item had not been sent before (and is now marked sent). */
  private boolean claim(UUID user, Item i) {
    return records.claimReminder(user, i.kind(), i.ref(), i.dueKey());
  }

  private void send(UUID user, List<Item> items, LocalDate today) {
    UUID cato = agents.byKey(user, CatoStructure.AGENT_KEY).map(a -> a.id()).orElse(null);
    ObjectNode ctx = Json.obj().put("type", "cato_reminders").put("day", today.toString()).put("url", "/career");
    ArrayNode list = ctx.putArray("items");
    items.forEach(i -> list.addObject().put("kind", i.kind()).put("id", i.ref().toString()).put("text", i.line()));
    String body = items.size() == 1 ? items.get(0).line() + "."
        : items.size() + " things from your Work record: " + String.join("; ", items.stream().map(Item::line).toList()) + ".";
    bus.raise(NotificationKind.INFO, cato, new NotificationContext(user, body, ctx, null, null, null,
        Duration.ofDays(7), NotificationPriority.NORMAL));
  }

  private static UUID id(ObjectNode row) {
    return UUID.fromString(row.path("id").asText());
  }
}
