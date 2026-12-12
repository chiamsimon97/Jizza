package com.jizza.engine.chat.background;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.background.BackgroundTasks;
import com.jizza.engine.api.chat.ChatService;
import com.jizza.engine.api.chat.TurnSubmission;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.enums.NotificationKind;
import com.jizza.engine.api.enums.NotificationPriority;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.event.PermissionAnswered;
import com.jizza.engine.api.notification.NotificationBus;
import com.jizza.engine.api.notification.NotificationContext;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.orchestrator.AssistantReply;
import com.jizza.engine.api.util.Json;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * G18. Each part is one ordinary chat turn in the task's own conversation, so it uses the same
 * agents, tools and guardrails as any chat; nothing here runs tools itself. Parts run one at a
 * time per task. A part being worked holds a lease; after a restart the lease runs out and the
 * part is tried again, with the agent told it was interrupted so it checks before redoing.
 */
@Service
public class BackgroundTaskService implements BackgroundTasks {

  private static final Logger log = LoggerFactory.getLogger(BackgroundTaskService.class);
  static final int MAX_PARTS = 20;
  static final Duration LEASE = Duration.ofMinutes(20);
  static final String STUCK = "STUCK:";

  private final JdbcTemplate jdbc;
  private final ObjectProvider<ChatService> chat;
  private final ObjectProvider<NotificationBus> bus;
  private final AgentDirectory agents;
  private final AuditLog audit;
  private final boolean enabled;
  private final boolean inline;
  private final ExecutorService workers = Executors.newFixedThreadPool(2, r -> {
    Thread t = new Thread(r, "jizza-background-task");
    t.setDaemon(true);
    return t;
  });

  public BackgroundTaskService(JdbcTemplate jdbc, ObjectProvider<ChatService> chat,
                               ObjectProvider<NotificationBus> bus, AgentDirectory agents,
                               AuditLog audit,
                               @Value("${jizza.background-tasks.enabled:true}") boolean enabled,
                               @Value("${jizza.background-tasks.inline:false}") boolean inline) {
    this.jdbc = jdbc;
    this.chat = chat;
    this.bus = bus;
    this.agents = agents;
    this.audit = audit;
    this.enabled = enabled;
    this.inline = inline;
  }

  private static final String COLUMNS = """
      id, title, ask, status, steps, max_minutes, spend_limit, spent, worked_minutes,
      conversation_id, asked_in, notification_id, last_error, started_at, finished_at, created_at
        from background_tasks""";

  @Override
  public List<Task> list(UUID userId) {
    return jdbc.query("select " + COLUMNS + " where user_id = ? order by created_at desc limit 100",
        (rs, i) -> row(rs), userId);
  }

  @Override
  public Task get(UUID userId, UUID taskId) {
    return jdbc.query("select " + COLUMNS + " where id = ? and user_id = ?", (rs, i) -> row(rs),
        taskId, userId).stream().findFirst().orElseThrow(() -> new NotFoundException("Task", taskId));
  }

  @Override
  public boolean worksIn(UUID userId, UUID conversationId) {
    if (userId == null || conversationId == null) return false;
    Integer n = jdbc.queryForObject(
        "select count(*) from background_tasks where user_id = ? and conversation_id = ?",
        Integer.class, userId, conversationId);
    return n != null && n > 0;
  }

  @Override
  public Task create(UUID userId, String title, String ask, List<String> parts, Integer maxMinutes,
                     Double spendLimit, UUID askedIn, boolean startNow) {
    String t = title == null ? "" : title.strip();
    String a = ask == null ? "" : ask.strip();
    if (t.isEmpty()) throw new ValidationException("Give the task a title");
    if (a.isEmpty()) a = t;
    if (t.length() > 200) t = t.substring(0, 200);
    if (a.length() > 8000) throw new ValidationException("Keep the ask under 8,000 characters");
    List<String> clean = new ArrayList<>();
    if (parts != null) for (String p : parts) if (p != null && !p.isBlank()) clean.add(oneLine(p, 300));
    if (clean.isEmpty()) clean.add(oneLine(t, 300));
    if (clean.size() > MAX_PARTS) throw new ValidationException("Split it into at most " + MAX_PARTS + " parts");
    int minutes = maxMinutes == null ? 120 : maxMinutes;
    if (minutes < 5 || minutes > 1440) throw new ValidationException("The time limit must be 5 minutes to 24 hours");
    double limit = spendLimit == null ? 2.0 : spendLimit;
    if (limit < 0) throw new ValidationException("The spend limit can't be negative");
    ArrayNode steps = Json.mapper().createArrayNode();
    for (String p : clean) steps.addObject().put("title", p).put("state", "pending");
    if (askedIn != null) {
      Integer mine = jdbc.queryForObject("select count(*) from conversations where id = ? and user_id = ?",
          Integer.class, askedIn, userId);
      if (mine == null || mine == 0) askedIn = null;
    }
    UUID id = jdbc.queryForObject("""
        insert into background_tasks (user_id, title, ask, status, steps, max_minutes, spend_limit,
                                      asked_in, started_at)
        values (?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?) returning id""", UUID.class, userId, t, a,
        startNow ? "running" : "proposed", Json.write(steps), minutes, limit, askedIn,
        startNow ? Timestamp.from(Instant.now()) : null);
    audit.record(userId, startNow ? ActorType.USER : ActorType.AGENT, null,
        startNow ? "background_task.started" : "background_task.proposed", id.toString(),
        Json.obj().put("parts", clean.size()));
    if (!startNow) askFirst(userId, id, t, clean, minutes, limit);
    return get(userId, id);
  }

  /** Jizza asks before starting: the parts, a rough estimate, and the limits it stops at. */
  private void askFirst(UUID userId, UUID taskId, String title, List<String> parts, int minutes,
                        double limit) {
    NotificationBus notes = bus.getIfAvailable();
    if (notes == null) return;
    int estimate = Math.min(minutes, Math.max(5, parts.size() * 4));
    StringBuilder body = new StringBuilder("Work on this in the background? ").append(title)
        .append("\nParts:");
    for (int i = 0; i < parts.size(); i++) body.append("\n").append(i + 1).append(". ").append(parts.get(i));
    body.append("\nEstimate: about ").append(estimate).append(" minutes. It stops at ")
        .append(minutes).append(" minutes or ").append(String.format(Locale.ROOT, "%.2f", limit))
        .append(" in AI spend, whichever comes first, and tells you when it's done or stuck.");
    var jizza = agents.orchestrator(userId);
    UUID n = notes.raise(NotificationKind.PERMISSION_REQUEST, jizza == null ? null : jizza.id(),
        new NotificationContext(userId, body.toString(), Json.obj()
            .put("backgroundTaskId", taskId.toString()).put("estimateMinutes", estimate)
            .put("why", "Background work needs your go-ahead"),
            null, null, null, Duration.ofDays(2), NotificationPriority.NORMAL)).id();
    jdbc.update("update background_tasks set notification_id = ? where id = ?", n, taskId);
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onAnswered(PermissionAnswered event) {
    var ids = jdbc.query("select id from background_tasks where notification_id = ? and status = 'proposed'",
        (rs, i) -> rs.getObject(1, UUID.class), event.notificationId());
    if (ids.isEmpty()) return;
    if (event.approved()) {
      jdbc.update("""
          update background_tasks set status = 'running', started_at = now(), updated_at = now()
           where id = ? and status = 'proposed'""", ids.get(0));
      audit.record(event.userId(), ActorType.USER, null, "background_task.started", ids.get(0).toString(), null);
      if (inline) workOutsideThisTransaction();
    } else {
      jdbc.update("update background_tasks set status = 'declined', finished_at = now() where id = ? and status = 'proposed'",
          ids.get(0));
    }
  }

  @Override
  public Task pause(UUID userId, UUID taskId) {
    get(userId, taskId);
    jdbc.update("update background_tasks set status = 'paused', updated_at = now() where id = ? and status = 'running'", taskId);
    return get(userId, taskId);
  }

  @Override
  public Task resume(UUID userId, UUID taskId) {
    Task t = get(userId, taskId);
    if (!List.of("paused", "stuck").contains(t.status())) throw new ValidationException("Only a paused or stuck task can go on");
    // Going on after a limit gives it a fresh allowance of the same size.
    jdbc.update("""
        update background_tasks set status = 'running', last_error = null, worked_minutes = 0,
               spent = 0, started_at = coalesce(started_at, now()), updated_at = now(),
               finished_at = null where id = ?""", taskId);
    if (inline) work();
    return get(userId, taskId);
  }

  @Override
  public Task stop(UUID userId, UUID taskId) {
    get(userId, taskId);
    jdbc.update("""
        update background_tasks set status = 'stopped', finished_at = now(), updated_at = now()
         where id = ? and status in ('proposed', 'running', 'paused', 'stuck')""", taskId);
    return get(userId, taskId);
  }

  // ── Working ────────────────────────────────────────────────────────────────

  /** After a restart, a part that was being worked goes back to waiting and is tried again. */
  @EventListener(ApplicationReadyEvent.class)
  public void afterRestart() {
    for (var r : jdbc.queryForList(
        "select id, steps, conversation_id from background_tasks where status = 'running'")) {
      ArrayNode steps = (ArrayNode) Json.read(r.get("steps").toString());
      boolean changed = false;
      for (JsonNode s : steps) {
        if ("running".equals(s.path("state").asText())) {
          ObjectNode part = (ObjectNode) s;
          part.put("state", "pending").put("interrupted", true);
          unconfirmed(part, (UUID) r.get("conversation_id"));
          changed = true;
        }
      }
      if (changed) {
        jdbc.update("update background_tasks set steps = ?::jsonb, working_until = null where id = ?",
            Json.write(steps), r.get("id"));
      }
    }
  }

  @Scheduled(fixedDelayString = "${jizza.background-tasks.sweep:PT20S}",
      initialDelayString = "${jizza.background-tasks.initial-delay:PT1M}")
  public void sweep() {
    if (!enabled || inline) return;
    for (UUID id : claimable()) {
      workers.submit(() -> {
        try {
          step(id);
        } catch (RuntimeException e) {
          log.warn("Background task {} failed a part", id, e);
        }
      });
    }
  }

  /** The approval's transaction has ended but is still bound to this thread; turns need their own. */
  private void workOutsideThisTransaction() {
    Thread t = new Thread(this::work, "jizza-background-task-inline");
    t.start();
    try {
      t.join();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  /** Works every running task to its end, on the calling thread (tests and the inline setting). */
  public void work() {
    for (int guard = 0; guard < 200; guard++) {
      List<UUID> ids = claimable();
      if (ids.isEmpty()) return;
      for (UUID id : ids) step(id);
    }
  }

  private List<UUID> claimable() {
    return jdbc.queryForList("""
        select id from background_tasks
         where status = 'running' and (working_until is null or working_until < now())
         order by updated_at limit 10""", UUID.class);
  }

  /** Works the next part of one task, if it can claim it. */
  void step(UUID taskId) {
    int claimed = jdbc.update("""
        update background_tasks set working_until = ? where id = ? and status = 'running'
           and (working_until is null or working_until < now())""",
        Timestamp.from(Instant.now().plus(LEASE)), taskId);
    if (claimed == 0) return;
    var r = jdbc.queryForMap("select * from background_tasks where id = ?", taskId);
    UUID userId = (UUID) r.get("user_id");
    String title = (String) r.get("title");
    ArrayNode steps = (ArrayNode) Json.read(r.get("steps").toString());
    double worked = ((Number) r.get("worked_minutes")).doubleValue();
    double spent = ((Number) r.get("spent")).doubleValue();
    int max = ((Number) r.get("max_minutes")).intValue();
    double limit = ((Number) r.get("spend_limit")).doubleValue();

    if (worked >= max) {
      stuck(userId, taskId, title, "It reached its " + max + "-minute limit");
      return;
    }
    if (spent >= limit) {
      stuck(userId, taskId, title, "It reached its spend limit");
      return;
    }
    int next = -1;
    for (int i = 0; i < steps.size(); i++) {
      if ("pending".equals(steps.get(i).path("state").asText())) {
        next = i;
        break;
      }
    }
    if (next < 0) {
      finish(userId, taskId, title, steps, (UUID) r.get("asked_in"));
      return;
    }
    ObjectNode part = (ObjectNode) steps.get(next);
    boolean interrupted = part.path("interrupted").asBoolean(false);
    part.put("state", "running").put("startedAt", Instant.now().toString()).remove("interrupted");
    save(taskId, steps);

    String prompt = prompt(title, (String) r.get("ask"), steps, next, interrupted);
    part.remove("unconfirmed"); // told once, in this attempt's prompt
    Instant began = Instant.now();
    UUID conversation = (UUID) r.get("conversation_id");
    String reply;
    String error = null;
    try {
      ChatService service = chat.getIfAvailable();
      if (service == null) throw new IllegalStateException("Chat isn't running");
      AssistantReply answer = service.submitAndWait(userId,
          new TurnSubmission(conversation, UUID.randomUUID(), prompt, "chat", false));
      reply = answer.text() == null ? "" : answer.text().strip();
      if (conversation == null && answer.conversationId() != null) {
        jdbc.update("update background_tasks set conversation_id = ? where id = ?", answer.conversationId(), taskId);
        jdbc.update("update conversations set title = ? where id = ? and user_id = ?",
            oneLine("Background: " + title, 120), answer.conversationId(), userId);
      }
    } catch (RuntimeException e) {
      reply = "";
      error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
    double minutes = Duration.between(began, Instant.now()).toMillis() / 60000.0;
    double cost = spendBetween(userId, began, Instant.now());

    // Re-read: the person may have paused or stopped it while the part ran.
    String status = jdbc.queryForObject("select status from background_tasks where id = ?", String.class, taskId);
    steps = (ArrayNode) Json.read(jdbc.queryForObject("select steps::text from background_tasks where id = ?",
        String.class, taskId));
    part = (ObjectNode) steps.get(next);
    part.put("finishedAt", Instant.now().toString());
    boolean stuck = error != null || reply.regionMatches(true, 0, STUCK, 0, STUCK.length());
    part.put("state", stuck ? "failed" : "done")
        .put("result", oneLine(error != null ? error : stuck ? reply.substring(STUCK.length()) : reply, 4000));
    jdbc.update("""
        update background_tasks set steps = ?::jsonb, worked_minutes = worked_minutes + ?,
               spent = spent + ?, working_until = null, updated_at = now() where id = ?""",
        Json.write(steps), minutes, cost, taskId);
    if (!"running".equals(status)) return;
    if (stuck) {
      stuck(userId, taskId, title, "Part " + (next + 1) + " needs you: "
          + oneLine(error != null ? error : reply.substring(STUCK.length()), 300));
    }
  }

  /**
   * The actions the cut-off attempt started whose result was never recorded, kept on the part so
   * the retry is told not to repeat them blindly (Hermes Agent's rule for resumed work).
   */
  void unconfirmed(ObjectNode part, UUID conversation) {
    if (conversation == null) return;
    Instant since;
    try {
      since = Instant.parse(part.path("startedAt").asText());
    } catch (RuntimeException e) {
      return;
    }
    try {
      java.util.Map<String, String> started = new java.util.LinkedHashMap<>();
      java.util.Set<String> finished = new java.util.HashSet<>();
      for (var row : jdbc.queryForList("""
          select e.payload::text as payload from job_events e join jobs j on j.id = e.job_id
           where j.conversation_id = ? and j.started_at >= ? and e.type = ?
           order by j.started_at, e.seq""", conversation, Timestamp.from(since.minusSeconds(5)),
          com.jizza.engine.api.activity.ActivityTypes.TOOL_CALL)) {
        JsonNode p = Json.read(String.valueOf(row.get("payload")));
        String id = p.path("id").asText("");
        if (id.isBlank()) continue;
        if ("started".equals(p.path("state").asText())) {
          started.put(id, p.path("label").asText(p.path("tool").asText("an action")));
        } else {
          finished.add(id);
        }
      }
      ArrayNode out = part.arrayNode();
      started.forEach((id, label) -> { if (!finished.contains(id)) out.add(label); });
      if (!out.isEmpty()) part.set("unconfirmed", out);
    } catch (RuntimeException e) {
      log.info("Could not read what the cut-off part had started: {}", e.getMessage());
    }
  }

  static String prompt(String title, String ask, ArrayNode steps, int next, boolean interrupted) {
    StringBuilder b = new StringBuilder("[Background task, not typed by the user just now] You are working ")
        .append("through a task the user approved, one part at a time, while they are away.\n")
        .append("Task: ").append(title).append("\nThe user's ask: ").append(ask).append("\nParts:");
    for (int i = 0; i < steps.size(); i++) {
      JsonNode s = steps.get(i);
      b.append("\n").append(i + 1).append(". ").append(s.path("title").asText()).append(" [")
          .append(i == next ? "now" : s.path("state").asText()).append("]");
      if ("done".equals(s.path("state").asText()) && !s.path("result").asText().isBlank()) {
        b.append("\n   Result: ").append(oneLine(s.path("result").asText(), 1200));
      }
    }
    b.append("\n\nNow do part ").append(next + 1).append(": ").append(steps.get(next).path("title").asText())
        .append(". Do it fully with your tools, then report what you found or did in a few lines.");
    if (interrupted) {
      b.append(" This part was cut off by a restart before: check what already happened before doing it again.");
      JsonNode unsure = steps.get(next).path("unconfirmed");
      if (unsure.isArray() && !unsure.isEmpty()) {
        List<String> names = new ArrayList<>();
        unsure.forEach(n -> names.add(n.asText()));
        b.append(" These actions had started when it was cut off, and Jizza never got their result: ")
            .append(String.join(", ", names)).append(". Do not repeat any of them unless you can see ")
            .append("for certain that it did not happen. If you cannot tell, start your reply with ")
            .append(STUCK).append(" and name the action, so the user checks it.");
      }
    }
    b.append(" Only this part; the next ones come later. If you cannot go on without the user, start your ")
        .append("reply with ").append(STUCK).append(" and say what you need.");
    return b.toString();
  }

  private void finish(UUID userId, UUID taskId, String title, ArrayNode steps, UUID askedIn) {
    int done = jdbc.update("""
        update background_tasks set status = 'done', finished_at = now(), working_until = null,
               updated_at = now() where id = ? and status = 'running'""", taskId);
    if (done == 0) return;
    tell(userId, "Done in the background: " + title + ". " + steps.size()
        + (steps.size() == 1 ? " part" : " parts") + " finished; the results are under Tasks.", taskId,
        NotificationPriority.NORMAL);
    audit.record(userId, ActorType.AGENT, null, "background_task.done", taskId.toString(), null);
  }

  private void stuck(UUID userId, UUID taskId, String title, String why) {
    int n = jdbc.update("""
        update background_tasks set status = 'stuck', last_error = ?, working_until = null,
               updated_at = now() where id = ? and status = 'running'""", oneLine(why, 1000), taskId);
    if (n == 0) return;
    tell(userId, "Background task stuck: " + title + ". " + why + ". You can let it go on or stop it under Tasks.",
        taskId, NotificationPriority.NORMAL);
    audit.record(userId, ActorType.AGENT, null, "background_task.stuck", taskId.toString(),
        Json.obj().put("why", oneLine(why, 300)));
  }

  private void tell(UUID userId, String text, UUID taskId, NotificationPriority priority) {
    NotificationBus notes = bus.getIfAvailable();
    if (notes == null) return;
    var jizza = agents.orchestrator(userId);
    notes.raise(NotificationKind.INFO, jizza == null ? null : jizza.id(), new NotificationContext(userId,
        text, Json.obj().put("backgroundTaskId", taskId.toString()).put("link", "/tasks/background?focus=" + taskId),
        null, null, null, null, priority));
  }

  /** What the person's AI use cost while a part ran: a close upper bound for the part itself. */
  private double spendBetween(UUID userId, Instant from, Instant to) {
    Double v = jdbc.queryForObject("""
        select coalesce(sum(cost_units), 0) from llm_usage where user_id = ? and created_at >= ? and created_at <= ?""",
        Double.class, userId, Timestamp.from(from), Timestamp.from(to.plusSeconds(1)));
    return v == null ? 0 : v;
  }

  private void save(UUID taskId, ArrayNode steps) {
    jdbc.update("update background_tasks set steps = ?::jsonb, updated_at = now() where id = ?",
        Json.write(steps), taskId);
  }

  private static Task row(ResultSet rs) throws SQLException {
    List<Step> steps = new ArrayList<>();
    for (JsonNode s : Json.read(rs.getString("steps"))) {
      steps.add(new Step(s.path("title").asText(), s.path("state").asText(),
          s.path("result").asText(null), instant(s.path("startedAt").asText(null)),
          instant(s.path("finishedAt").asText(null))));
    }
    return new Task(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("ask"),
        rs.getString("status"), steps, rs.getInt("max_minutes"), rs.getDouble("spend_limit"),
        rs.getDouble("spent"), rs.getDouble("worked_minutes"), rs.getObject("conversation_id", UUID.class),
        rs.getObject("asked_in", UUID.class), rs.getObject("notification_id", UUID.class),
        rs.getString("last_error"), ts(rs.getTimestamp("started_at")), ts(rs.getTimestamp("finished_at")),
        ts(rs.getTimestamp("created_at")));
  }

  private static Instant instant(String s) {
    return s == null || s.isBlank() ? null : Instant.parse(s);
  }

  private static Instant ts(Timestamp t) {
    return t == null ? null : t.toInstant();
  }

  static String oneLine(String text, int max) {
    if (text == null) return "";
    String one = text.strip().replaceAll("[ \\t]+", " ");
    return one.length() <= max ? one : one.substring(0, max - 1) + "…";
  }
}
