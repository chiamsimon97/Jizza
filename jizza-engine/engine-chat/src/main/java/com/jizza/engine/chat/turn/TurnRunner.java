package com.jizza.engine.chat.turn;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.activity.Activity;
import com.jizza.engine.api.activity.ActivityTypes;
import com.jizza.engine.api.activity.JobCancelledException;
import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.chat.ChatFileAccess;
import com.jizza.engine.api.chat.ChatService;
import com.jizza.engine.api.chat.JobDto;
import com.jizza.engine.api.chat.JobEventDto;
import com.jizza.engine.api.chat.TurnRef;
import com.jizza.engine.api.chat.TurnSubmission;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.error.FriendlyErrors;
import com.jizza.engine.api.error.JizzaException;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.chat.ChatShortcut;
import com.jizza.engine.api.llm.Msg;
import com.jizza.engine.api.memory.MemoryLearner;
import com.jizza.engine.api.memory.OutputLearner;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import com.jizza.engine.api.orchestrator.AssistantReply;
import com.jizza.engine.api.orchestrator.Orchestrator;
import com.jizza.engine.api.orchestrator.UiAction;
import com.jizza.engine.api.orchestrator.UserSteps;
import com.jizza.engine.api.realtime.RealtimeGateway;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.chat.activity.JobRecorder;
import com.jizza.engine.chat.activity.JobSummaries;
import com.jizza.engine.chat.thread.ThreadGuideKeeper;
import com.jizza.engine.chat.thread.ThreadService;
import com.jizza.engine.api.chat.ChatScope;
import com.jizza.engine.persistence.entity.ChatJobEntity;
import com.jizza.engine.persistence.repository.JobEventRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * Runs each chat turn as a job in the background (R43/R53).
 *
 * <p>Sending a message stores it, starts the job and returns at once. The job runs Jizza with a
 * {@link JobRecorder} current on its thread, so everything it does -- Jizza's words as they are
 * written, its tasks to specialists and their answers, the APIs they call, the memory they are
 * given -- reaches the user's socket as it happens and is kept for the Activity panel. The reply is
 * the job's last event.
 */
@Service
public class TurnRunner implements ChatService {

  private static final Logger log = LoggerFactory.getLogger(TurnRunner.class);

  /** How long an incognito job's events stay in memory for a client to catch up. */
  private static final Duration INCOGNITO_RETENTION = Duration.ofMinutes(10);

  private final TurnStore store;
  private final Orchestrator orchestrator;
  private final JobEventRepository events;
  private final AuditLog audit;
  private final ObjectProvider<RealtimeGateway> realtime;
  private final ObjectProvider<MemoryLearner> learner;
  private final ObjectProvider<OutputLearner> outputLearner;
  private final TransactionTemplate eventTx;
  private final ExecutorService runner =
      Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("jizza-turn-", 0).factory());

  /** Jobs still running, plus incognito jobs kept briefly after they finish. */
  private final Map<UUID, Active> active = new ConcurrentHashMap<>();

  private record Active(UUID userId, JobRecorder recorder, CompletableFuture<AssistantReply> reply,
                        boolean incognito, String title, Instant startedAt) {}

  private final ObjectProvider<ConversationUpkeep> upkeep;
  private final ObjectProvider<ThreadService> threads;
  private final ObjectProvider<ThreadGuideKeeper> guides;
  private final ObjectProvider<com.jizza.engine.chat.thread.ThreadCoordinator> coordinator;
  private ObjectProvider<ChatShortcut> shortcuts;

  private ObjectProvider<com.jizza.engine.chat.thread.SpecialistRouter> specialists;

  /** Hands a plain chat's money messages to Kai; optional for isolated tests. */
  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setSpecialists(ObjectProvider<com.jizza.engine.chat.thread.SpecialistRouter> specialists) {
    this.specialists = specialists;
  }

  /** Slash commands the app answers itself, such as {@code /run}; optional for isolated tests. */
  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setShortcuts(ObjectProvider<ChatShortcut> shortcuts) {
    this.shortcuts = shortcuts;
  }

  public TurnRunner(TurnStore store, Orchestrator orchestrator, JobEventRepository events,
                    AuditLog audit, ObjectProvider<RealtimeGateway> realtime,
                    ObjectProvider<MemoryLearner> learner, ObjectProvider<OutputLearner> outputLearner,
                    PlatformTransactionManager transactions, ObjectProvider<ConversationUpkeep> upkeep,
                    ObjectProvider<ThreadService> threads, ObjectProvider<ThreadGuideKeeper> guides,
                    ObjectProvider<com.jizza.engine.chat.thread.ThreadCoordinator> coordinator) {
    this.coordinator = coordinator;
    this.upkeep = upkeep;
    this.threads = threads;
    this.guides = guides;
    this.store = store;
    this.orchestrator = orchestrator;
    this.events = events;
    this.audit = audit;
    this.realtime = realtime;
    this.learner = learner;
    this.outputLearner = outputLearner;
    this.eventTx = new TransactionTemplate(transactions);
    this.eventTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  @Override
  public TurnRef submit(UUID userId, TurnSubmission submission) {
    return start(userId, submission).ref();
  }

  @Override
  public AssistantReply submitAndWait(UUID userId, TurnSubmission submission) {
    Started started = start(userId, submission);
    try {
      return started.reply().join();
    } catch (CompletionException e) {
      if (e.getCause() instanceof RuntimeException cause) throw cause;
      throw e;
    }
  }

  private record Started(TurnRef ref, CompletableFuture<AssistantReply> reply) {}

  private Started start(UUID userId, TurnSubmission s) {
    if (s.text() == null || s.text().isBlank()) throw new ValidationException("The message is empty");
    purgeIncognito();

    if (s.incognito()) {
      UUID jobId = UUID.randomUUID();
      TurnRef ref = new TurnRef(jobId, null, null, null, true);
      return new Started(ref, launch(userId, ref, s, List.of(), false, null));
    }

    var existing = store.existing(userId, s.conversationId(), s.clientMessageId());
    if (existing.isPresent()) {
      Active running = active.get(existing.get().jobId());
      return new Started(existing.get(),
          running != null ? running.reply() : CompletableFuture.completedFuture(replyFor(existing.get())));
    }

    TurnRef ref = store.begin(userId, s.conversationId(), s.clientMessageId(), s.text());
    audit.record(userId, ActorType.USER, userId, "chat.message", ref.conversationId().toString(),
        Json.obj().put("messageId", ref.userMessageId().toString()).put("jobId", ref.jobId().toString()));
    List<Msg> history = store.history(ref.conversationId(), ref.userMessageId());
    return new Started(ref, launch(userId, ref, s, history, true, null));
  }

  /**
   * Something happened in a conversation that nobody typed (an approval was answered), and Jizza
   * should report on it in its own words. {@code note} is the line the conversation shows;
   * {@code prepare} runs first inside the new job (so whatever it does shows in Activity) and
   * returns what Jizza is told. Waits its turn if Jizza is mid-reply in that conversation.
   */
  public TurnRef continueConversation(UUID userId, UUID conversationId, String note,
                                      ObjectNode noteData, Supplier<String> prepare) {
    return continueConversation(userId, conversationId, "continuation", null, note, noteData, prepare);
  }

  /**
   * As above, for any job nobody typed: {@code origin} says what started it ({@code signal} when a
   * specialist flagged something on a plan), {@code planId} the plan it concerns. A null
   * conversation starts a new one.
   */
  public TurnRef continueConversation(UUID userId, UUID conversationId, String origin, UUID planId,
                                      String note, ObjectNode noteData, Supplier<String> prepare) {
    TurnRef ref = null;
    Instant giveUp = Instant.now().plus(CONTINUATION_WAIT);
    while (ref == null) {
      try {
        ref = store.beginContinuation(userId, conversationId, origin, planId, note, noteData, note);
      } catch (com.jizza.engine.api.error.ConflictException busy) {
        if (Instant.now().isAfter(giveUp)) throw busy;
        try {
          Thread.sleep(500);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw busy;
        }
      }
    }
    List<Msg> history = store.history(ref.conversationId(), ref.userMessageId());
    // On the chat screen, so Jizza can put a question with one-tap answers to the user.
    TurnSubmission s = new TurnSubmission(ref.conversationId(), null, note, "chat", false);
    launch(userId, ref, s, history, true, new Continuation(origin, prepare, noteData));
    return ref;
  }

  /**
   * A message the user wrote somewhere else, moved here and answered: {@code handoff} from the
   * main chat into a thread, {@code handback} from a thread to the main chat. The conversation
   * keeps {@code text} as the user's message; the agent answering is told {@code input}, which
   * says where it came from. Nothing is learned from it again: it was learned where it was typed.
   *
   * @throws com.jizza.engine.api.error.ConflictException while a reply is running there
   */
  public TurnRef handOff(UUID userId, UUID conversationId, String text, String input, String origin) {
    TurnRef ref = store.begin(userId, conversationId, UUID.randomUUID(), text, origin);
    audit.record(userId, ActorType.AGENT, null, "chat.message", ref.conversationId().toString(),
        Json.obj().put("messageId", ref.userMessageId().toString()).put("jobId", ref.jobId().toString())
            .put("origin", origin));
    List<Msg> history = store.history(ref.conversationId(), ref.userMessageId());
    TurnSubmission s = new TurnSubmission(ref.conversationId(), null, text, "chat", false);
    launch(userId, ref, s, history, true, new Continuation(origin, () -> input, null));
    return ref;
  }

  /**
   * G21: picks up a reply that a restart cut off. A new continuation job answers the same message,
   * told which steps had already finished, so it does not do again what already changed something.
   * App actions are also guarded by their once-only record.
   */
  @Override
  public TurnRef resume(UUID userId, UUID jobId) {
    String asked = store.claimInterrupted(userId, jobId);
    ChatJobEntity job = store.job(userId, jobId);
    java.util.Map<String, String> labels = new java.util.LinkedHashMap<>();
    java.util.Map<String, String> states = new java.util.LinkedHashMap<>();
    for (var e : events.findByJobIdOrderBySeqAsc(jobId)) {
      if (!com.jizza.engine.api.activity.ActivityTypes.TOOL_CALL.equals(e.getType())) continue;
      var p = e.getPayload();
      String id = p.path("id").asText(String.valueOf(e.getSeq()));
      labels.put(id, p.path("label").asText(p.path("tool").asText("a step")));
      states.put(id, p.path("state").asText(""));
    }
    String prompt = resumePrompt(asked, labels, states);
    com.fasterxml.jackson.databind.node.ObjectNode noteData = Json.obj()
        .put("resumedJobId", jobId.toString());
    return continueConversation(userId, job.getConversationId(), "continuation", null,
        "You asked Jizza to continue after a restart.", noteData, () -> prompt);
  }

  /**
   * The prompt that continues a reply cut off by a restart. Steps that started and never recorded a
   * result are named as unconfirmed, with the same rule a background task's retry gets: never
   * repeat one unless it certainly did not happen, otherwise stop and name it so the user checks.
   */
  static String resumePrompt(String asked, java.util.Map<String, String> labels,
                             java.util.Map<String, String> states) {
    List<String> lines = new java.util.ArrayList<>();
    List<String> unconfirmed = new java.util.ArrayList<>();
    labels.forEach((id, label) -> {
      String state = states.getOrDefault(id, "");
      switch (state) {
        case "done" -> lines.add("- " + label + ": finished");
        case "failed" -> lines.add("- " + label + ": failed");
        default -> {
          lines.add("- " + label + ": was running when Jizza stopped (it may or may not have happened)");
          unconfirmed.add(label);
        }
      }
    });
    StringBuilder b = new StringBuilder("[System event, not typed by the user] Jizza restarted while ")
        .append("answering the user's message below, and the user asked to continue. ")
        .append(lines.isEmpty() ? "No step had finished yet." : "Steps from before the restart:\n"
            + String.join("\n", lines))
        .append("\nDo not do again a step that finished and changed something; say it is done.");
    if (!unconfirmed.isEmpty()) {
      b.append(" These actions had started when Jizza stopped, and Jizza never got their result: ")
          .append(String.join(", ", unconfirmed)).append(". Do not repeat any of them unless you can see ")
          .append("for certain that it did not happen. If you cannot tell, do not repeat it: tell the user ")
          .append("which action may already have happened and ask them to check before you go on.");
    }
    b.append(" Then carry on and answer the message.\n<message>").append(asked).append("</message>");
    return b.toString();
  }

  /** How long a continuation waits for a reply already running in its conversation. */
  private static final Duration CONTINUATION_WAIT = Duration.ofMinutes(5);

  private record Continuation(String origin, Supplier<String> prepare, ObjectNode noteData) {}

  private CompletableFuture<AssistantReply> launch(UUID userId, TurnRef ref, TurnSubmission s,
                                                   List<Msg> history, boolean persist,
                                                   Continuation continuation) {
    String origin = continuation != null ? continuation.origin() : persist ? "chat" : "incognito";
    JobRecorder recorder = new JobRecorder(ref.jobId(), userId, ref.conversationId(), origin, persist,
        events, eventTx, realtime.getIfAvailable());
    CompletableFuture<AssistantReply> reply = new CompletableFuture<>();
    active.put(ref.jobId(), new Active(userId, recorder, reply, !persist,
        JobSummaries.title(s.text()), Instant.now()));

    recorder.emit(event(ActivityTypes.JOB_STARTED, p -> {
      p.put("title", JobSummaries.title(s.text()));
      if (ref.userMessageId() != null) p.put("userMessageId", ref.userMessageId().toString());
      if (ref.assistantMessageId() != null) p.put("assistantMessageId", ref.assistantMessageId().toString());
      if (continuation != null) {
        p.put("origin", continuation.origin()).put("note", s.text());
        if (continuation.noteData() != null) p.set("noteData", continuation.noteData());
      }
    }));
    runner.submit(() -> run(userId, ref, s, history, recorder, reply, continuation));
    return reply;
  }

  private void run(UUID userId, TurnRef ref, TurnSubmission s, List<Msg> history,
                   JobRecorder recorder, CompletableFuture<AssistantReply> reply,
                   Continuation continuation) {
    boolean persist = !ref.incognito();
    Orchestrator.Turn turn = null;
    try {
      // A slash command such as /run is answered here, with no model call at all.
      Optional<Orchestrator.Turn> direct = continuation == null
          ? shortcut(userId, ref.conversationId(), s.text(), s.context(), ref.incognito())
          : Optional.empty();
      String input = continuation == null ? s.text() : Activity.run(recorder, continuation.prepare());
      // Where this turn is: the main chat, where Jizza coordinates, or a thread and its lead.
      ThreadService.Framing framing = ref.conversationId() == null ? null
          : threads.getObject().frame(userId, ref.conversationId());
      List<Msg> told = framing == null || framing.preamble() == null ? history
          : prepend(Msg.system(framing.preamble()), history);
      // "@Kai …": the agent the user named answers this message itself, wherever it was typed.
      com.jizza.engine.persistence.entity.AgentEntity named = continuation == null && direct.isEmpty()
          ? mentioned(userId, s.text(), s.context()) : null;
      // In a chat without threads, a message in Kai's area goes to Kai the same way.
      com.jizza.engine.persistence.entity.AgentEntity mentioned = named != null
          || continuation != null || direct.isPresent() || framing == null
          ? named : specialistFor(framing, s.screen(), s.text(), history);
      // The model and depth this chat is set to, unless this message asked for its own.
      com.fasterxml.jackson.databind.JsonNode asked = withChoice(s.context(),
          ref.incognito() ? null : store.settings(ref.conversationId()));
      Orchestrator.TurnInput turnInput =
          new Orchestrator.TurnInput(input, s.screen(), told, ref.userMessageId(), screenContext(asked));
      // The reply may read the PDFs and photos the user attached; routing it does not.
      Supplier<Orchestrator.Turn> respond = () -> ChatFileAccess.run(userId, () ->
          mentioned != null ? orchestrator.respondAs(userId, mentioned.getId(), turnInput)
          : framing != null && framing.lead() != null
              ? orchestrator.respondAs(userId, framing.lead().getId(), turnInput)
              : orchestrator.respond(userId, turnInput));
      // Jizza coordinates the conversation's threads: a message the user typed goes first to
      // where it belongs, and is answered there instead of here.
      Optional<Orchestrator.Turn> routed = direct.isPresent() ? direct
          : continuation == null && framing != null && mentioned == null
          ? coordinator.getIfAvailable() == null ? Optional.empty()
              : Activity.run(recorder, () -> coordinator.getObject().coordinate(framing.scope(), s.text(), history))
          : Optional.empty();
      turn = routed.isPresent() ? routed.get() : Activity.run(recorder, () -> framing == null ? respond.get()
          : ChatScope.run(framing.scope(), () -> withThreadActions(respond.get(), framing.scope())));
      Orchestrator.Turn done = routed.isPresent() ? turn : withSignInSteps(turn, recorder.all());
      AssistantReply answer = new AssistantReply(ref.conversationId(), ref.assistantMessageId(),
          done.text(), contributors(done), done.actions());
      // A message Jizza moved on is answered by Jizza saying where it went, not by the lead.
      com.jizza.engine.persistence.entity.AgentEntity answeredBy = routed.isPresent() ? null
          : mentioned != null ? mentioned : framing == null ? null : framing.lead();
      ObjectNode lead = answeredBy == null ? null : Json.obj()
          .put("agentId", answeredBy.getId().toString())
          .put("key", answeredBy.getKey())
          .put("name", answeredBy.getName());
      String summary = JobSummaries.summarize(recorder.all());
      // The web pages this reply drew on, shown as chips under it.
      com.fasterxml.jackson.databind.node.ArrayNode sources = webSources(recorder.all());
      // Which model answered, and who else worked on it (F6).
      ObjectNode answeredWith = routed.isPresent() ? null : answeredWith(recorder.all());
      com.fasterxml.jackson.databind.node.ArrayNode team = routed.isPresent() ? null
          : team(recorder.all(), done.delegations());
      // A reply that left a call waiting for the user's approval is done talking, not done working.
      String status = recorder.all().stream()
          .anyMatch(e -> ActivityTypes.APPROVAL_REQUIRED.equals(e.type()))
          ? ChatJobEntity.AWAITING_USER : ChatJobEntity.COMPLETED;

      // The closing event is written before the job row says it finished, so anyone who sees a
      // finished job can also read how it ended.
      recorder.emit(event(ActivityTypes.JOB_COMPLETED, p -> {
        p.put("text", done.text());
        p.put("summary", summary);
        p.set("contributors", Json.toNode(answer.contributors()));
        p.set("actions", Json.toNode(answer.actions()));
        p.put("inputTokens", done.inputTokens()).put("outputTokens", done.outputTokens());
        p.put("status", status);
        if (lead != null) p.set("lead", lead);
        if (!sources.isEmpty()) p.set("sources", sources);
        if (answeredWith != null) p.set("model", answeredWith);
        if (team != null && !team.isEmpty()) p.set("team", team);
      }));
      if (persist) {
        ObjectNode meta = metadata(ref, answer);
        if (lead != null) meta.set("lead", lead);
        // "Try again" keeps the answers this one replaced, so the user can page back to them.
        com.fasterxml.jackson.databind.node.ArrayNode versions = earlierVersions(s.context());
        if (versions != null) meta.set(VERSIONS, versions);
        if (!sources.isEmpty()) meta.set("sources", sources);
        if (answeredWith != null) meta.set("model", answeredWith);
        if (team != null && !team.isEmpty()) meta.set("team", team);
        if (s.context() != null && "deep".equalsIgnoreCase(s.context().path("depth").asText())) {
          meta.put("deep", true);
        }
        store.finish(ref.jobId(), status, done.text(), meta, summary, done);
      }
      if (persist) {
        // Durable facts in what the user said, and in what the job fetched, are kept (off this
        // thread unless configured otherwise). Bound to the job so what is saved shows under it.
        // Incognito turns never reach here: they read memory but never write it.
        Activity.run(recorder, () -> {
          // A continuation's input is a system event, not the user's words: nothing to learn there,
          // except a message moved here, which is. A message moved out of this chat is learned
          // where it went, so a fact belongs to the thread that worked on it.
          boolean moved = continuation != null
              && ("handoff".equals(continuation.origin()) || "handback".equals(continuation.origin()));
          boolean movedAway = answer.actions() != null && answer.actions().stream()
              .anyMatch(a -> UiAction.THREAD_OPENED.equals(a.type())
                  || UiAction.THREAD_HANDBACK.equals(a.type()));
          if ((continuation == null || moved) && !movedAway && direct.isEmpty()) {
            java.util.Set<String> handled = handledAgents(answer.actions(), answeredBy);
            learner.ifAvailable(l -> l.afterTurn(new MemoryLearner.Turn(userId, ref.conversationId(),
                ref.userMessageId(), s.text(), done.text(), handled)));
          }
          List<OutputLearner.Finding> found = findings(recorder.all());
          if (!found.isEmpty()) {
            outputLearner.ifAvailable(l -> l.afterJob(new OutputLearner.JobOutput(userId,
                ref.conversationId(), ref.jobId(), s.text(), found)));
          }
          // A title after the first exchange, and a summary once the chat outgrows the window.
          upkeep.ifAvailable(u -> u.afterTurn(userId, ref.conversationId()));
          // A thread's guide learns from each exchange in it.
          if (framing != null && framing.thread()) {
            guides.ifAvailable(g -> g.afterTurn(userId, ref.conversationId(), s.text(), done.text()));
          }
          return null;
        });
      }
      reply.complete(answer);
    } catch (JobCancelledException e) {
      String partial = recorder.partialText();
      String summary = JobSummaries.summarize(recorder.all()) + " Stopped by you.";
      recorder.emit(event(ActivityTypes.JOB_CANCELLED, p -> p.put("text", partial).put("summary", summary)));
      if (persist) store.finish(ref.jobId(), ChatJobEntity.CANCELLED, partial, null, summary, null);
      audit.record(userId, ActorType.USER, userId, "chat.turn.cancel", ref.jobId().toString(), null);
      reply.completeExceptionally(new JizzaException(org.springframework.http.HttpStatus.CONFLICT,
          "turn-cancelled", "Stopped", "The turn was stopped before it finished"));
    } catch (RuntimeException e) {
      // Our own failures (the model provider, a bug) are logged in full with a reference, and the
      // person sees a plain message quoting it; errors about what they did pass through as they are.
      String reference = FriendlyErrors.isInternal(e) ? FriendlyErrors.newReference() : null;
      if (reference != null) {
        log.error("Chat turn {} failed (reference {})", ref.jobId(), reference, e);
      } else {
        log.warn("Chat turn {} failed: {}", ref.jobId(), e.getMessage());
      }
      JizzaException shown = FriendlyErrors.forPerson(e, reference);
      String title = shown.title();
      String detail = shown.getMessage() == null ? "The turn failed" : shown.getMessage();
      String type = e instanceof JizzaException ? shown.type() : "turn-failed";
      String summary = JobSummaries.summarize(recorder.all()) + " Stopped: " + detail;
      recorder.emit(event(ActivityTypes.JOB_FAILED, p -> p.put("title", title).put("detail", detail)
          .put("problemType", type)));
      if (persist) {
        try {
          store.finish(ref.jobId(), ChatJobEntity.FAILED, detail, null, summary, null);
        } catch (RuntimeException inner) {
          log.warn("Could not record the failure of turn {}", ref.jobId(), inner);
        }
      }
      reply.completeExceptionally(shown);
    } finally {
      if (persist) active.remove(ref.jobId());
    }
  }

  /**
   * What the client said about the screen, without the time zone it adds to every turn (that is
   * for reading dates such as "tomorrow", not something on screen); null when nothing is left.
   */
  static com.fasterxml.jackson.databind.JsonNode screenContext(com.fasterxml.jackson.databind.JsonNode context) {
    if (!(context instanceof ObjectNode object)
        || !(object.has("timeZone") || object.has(VERSIONS) || object.has(MENTION))) {
      return context;
    }
    ObjectNode rest = object.deepCopy();
    rest.remove("timeZone");
    rest.remove(VERSIONS);
    rest.remove(MENTION);
    return rest.isEmpty() ? null : rest;
  }

  /**
   * Every page the job's agents searched, read or cited, first mention first, each address once,
   * at most {@link com.jizza.engine.api.llm.WebSources#MAX}.
   */
  static com.fasterxml.jackson.databind.node.ArrayNode webSources(List<JobEventDto> events) {
    com.fasterxml.jackson.databind.node.ArrayNode out = Json.mapper().createArrayNode();
    java.util.Set<String> seen = new java.util.HashSet<>();
    for (JobEventDto e : events) {
      if (!ActivityTypes.WEB_SOURCES.equals(e.type()) || e.payload() == null) continue;
      for (com.fasterxml.jackson.databind.JsonNode source : e.payload().path("sources")) {
        String url = source.path("url").asText("");
        if (url.isBlank() || !seen.add(url)) continue;
        if (out.size() >= com.jizza.engine.api.llm.WebSources.MAX) return out;
        out.add(source.deepCopy());
      }
    }
    return out;
  }

  /**
   * The turn's context with the chat's own model and depth filled in where the message did not say;
   * the context unchanged when the chat is on Auto and normal, or there is no saved chat.
   */
  static com.fasterxml.jackson.databind.JsonNode withChoice(
      com.fasterxml.jackson.databind.JsonNode context,
      com.jizza.engine.persistence.entity.ConversationEntity chat) {
    if (chat == null || (chat.getModel() == null && chat.getDepth() == null)) return context;
    ObjectNode out = context instanceof ObjectNode o ? o.deepCopy() : Json.obj();
    if (chat.getModel() != null && !out.has("model")) out.put("model", chat.getModel());
    if (chat.getDepth() != null && !out.has("depth")) out.put("depth", chat.getDepth());
    return out;
  }

  /** The model the answering agent used: the last agent whose run finished, since it waits for its helpers. */
  static ObjectNode answeredWith(List<JobEventDto> events) {
    for (int i = events.size() - 1; i >= 0; i--) {
      JobEventDto e = events.get(i);
      if (!ActivityTypes.AGENT_USAGE.equals(e.type()) || e.payload() == null) continue;
      ObjectNode model = Json.obj().put("ref", e.payload().path("model").asText(""))
          .put("label", e.payload().path("modelLabel").asText(e.payload().path("model").asText("")));
      if (e.payload().path("ownKey").asBoolean(false)) model.put("ownKey", true);
      return model;
    }
    return null;
  }

  /**
   * Who else worked on the reply: each specialist the answering agent asked, with the model it used,
   * what it cost and the task it was given (F6). Empty when nobody else did.
   */
  static com.fasterxml.jackson.databind.node.ArrayNode team(List<JobEventDto> events,
                                                           List<Orchestrator.Delegation> delegations) {
    com.fasterxml.jackson.databind.node.ArrayNode out = Json.mapper().createArrayNode();
    int last = -1;
    for (int i = events.size() - 1; i >= 0; i--) {
      if (ActivityTypes.AGENT_USAGE.equals(events.get(i).type())) {
        last = i;
        break;
      }
    }
    if (last < 0) return out;
    java.util.Map<UUID, java.util.Deque<String>> tasks = new java.util.HashMap<>();
    if (delegations != null) {
      for (Orchestrator.Delegation d : delegations) {
        if (d.agentId() != null) tasks.computeIfAbsent(d.agentId(), k -> new java.util.ArrayDeque<>()).add(
            d.task() == null ? "" : d.task());
      }
    }
    for (int i = 0; i < last; i++) {
      JobEventDto e = events.get(i);
      if (!ActivityTypes.AGENT_USAGE.equals(e.type()) || e.payload() == null) continue;
      var p = e.payload();
      ObjectNode member = Json.obj()
          .put("name", e.agentName() == null ? "" : e.agentName())
          .put("key", p.path("agentKey").asText(""))
          .put("model", p.path("modelLabel").asText(p.path("model").asText("")))
          .put("inputTokens", p.path("inputTokens").asInt())
          .put("outputTokens", p.path("outputTokens").asInt())
          .put("cost", p.path("cost").asDouble());
      if (p.path("ownKey").asBoolean(false)) member.put("ownKey", true);
      if (e.agentId() != null) {
        member.put("agentId", e.agentId().toString());
        var queue = tasks.get(e.agentId());
        String task = queue == null ? null : queue.poll();
        if (task != null && !task.isBlank()) {
          member.put("task", task.length() > 200 ? task.substring(0, 199) + "…" : task);
        }
      }
      out.add(member);
    }
    return out;
  }

  /** The agent an "@Name" in the message picked to answer it: its id, in the turn's context. */
  static final String MENTION = "mention";

  /** The id the client sent as the mentioned agent, or null when there is none or it is not an id. */
  static UUID mentionOf(com.fasterxml.jackson.databind.JsonNode context) {
    String id = context == null ? "" : context.path(MENTION).asText("");
    if (id.isBlank()) return null;
    try {
      return UUID.fromString(id);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  /**
   * The user's own enabled specialist the message is for, or null: Jizza itself, another user's
   * agent or a switched-off one is answered the usual way. The client says which one it picked; a
   * message that starts with "@Name" says so too, so an edit or "Try again" keeps its addressee.
   */
  /** The specialist who answers this message in a plain main chat, or null for Jizza. */
  private com.jizza.engine.persistence.entity.AgentEntity specialistFor(ThreadService.Framing framing,
                                                                        String screen, String text,
                                                                        List<Msg> history) {
    var router = specialists == null ? null : specialists.getIfAvailable();
    if (router == null) return null;
    return router.route(framing.scope(), screen, text, history).orElse(null);
  }

  private com.jizza.engine.persistence.entity.AgentEntity mentioned(UUID userId, String text,
                                                                   com.fasterxml.jackson.databind.JsonNode context) {
    ThreadService service = threads.getIfAvailable();
    if (service == null) return null;
    UUID id = mentionOf(context);
    if (id != null) {
      return service.agent(id)
          .filter(a -> userId.equals(a.getUserId()) && !a.isOrchestrator() && a.isEnabled())
          .orElse(null);
    }
    if (text == null || !text.startsWith("@")) return null;
    return addressee(text, service.leads(userId));
  }

  /**
   * The agent whose "@name" or "@key" starts the message, followed by a space, punctuation or the
   * end; the longest that fits wins, so "@Kai Tax" is not taken for "@Kai".
   */
  static com.jizza.engine.persistence.entity.AgentEntity addressee(
      String text, List<com.jizza.engine.persistence.entity.AgentEntity> agents) {
    if (text == null || !text.startsWith("@")) return null;
    String rest = text.substring(1).toLowerCase(java.util.Locale.ROOT);
    com.jizza.engine.persistence.entity.AgentEntity best = null;
    int bestLength = 0;
    for (com.jizza.engine.persistence.entity.AgentEntity a : agents) {
      for (String label : new String[] {a.getName(), a.getKey()}) {
        if (label == null || label.isBlank() || label.length() <= bestLength) continue;
        String l = label.toLowerCase(java.util.Locale.ROOT);
        if (!rest.startsWith(l)) continue;
        if (rest.length() == l.length() || ",.:;!? \t\n".indexOf(rest.charAt(l.length())) >= 0) {
          best = a;
          bestLength = label.length();
        }
      }
    }
    return best;
  }

  /** The answers a "Try again" replaced, oldest first, kept with the new reply. Never sent to the model. */
  static final String VERSIONS = "versions";
  static final int MAX_VERSIONS = 5;
  static final int MAX_VERSION_CHARS = 20_000;

  /**
   * The earlier answers the client sent with a "Try again", trimmed to the last {@link
   * #MAX_VERSIONS} and to {@link #MAX_VERSION_CHARS} each; null when there are none.
   */
  static com.fasterxml.jackson.databind.node.ArrayNode earlierVersions(
      com.fasterxml.jackson.databind.JsonNode context) {
    if (context == null || !context.path(VERSIONS).isArray()) return null;
    List<ObjectNode> kept = new java.util.ArrayList<>();
    for (com.fasterxml.jackson.databind.JsonNode v : context.path(VERSIONS)) {
      String text = v.isTextual() ? v.asText() : v.path("text").asText("");
      if (text.isBlank()) continue;
      ObjectNode version = Json.obj().put("text",
          text.length() > MAX_VERSION_CHARS ? text.substring(0, MAX_VERSION_CHARS) : text);
      if (v.path("deep").asBoolean(false)) version.put("deep", true);
      // Which model wrote it, as the reply said when it came: shown beside it to compare.
      if (v.path("model").isObject()) {
        ObjectNode model = Json.obj();
        for (String f : new String[] {"ref", "label"}) {
          String value = v.path("model").path(f).asText("");
          if (!value.isBlank()) model.put(f, value.length() > 200 ? value.substring(0, 200) : value);
        }
        if (v.path("model").path("ownKey").asBoolean(false)) model.put("ownKey", true);
        if (!model.isEmpty()) version.set("model", model);
      }
      kept.add(version);
    }
    if (kept.isEmpty()) return null;
    com.fasterxml.jackson.databind.node.ArrayNode out = Json.mapper().createArrayNode();
    kept.subList(Math.max(0, kept.size() - MAX_VERSIONS), kept.size()).forEach(out::add);
    return out;
  }

  /**
   * The reply of the first shortcut that answers: slash commands first, then (in a stored
   * conversation only) the ones that read plain requests, such as running a saved workflow.
   */
  private Optional<Orchestrator.Turn> shortcut(UUID userId, UUID conversationId, String text,
                                               com.fasterxml.jackson.databind.JsonNode context,
                                               boolean incognito) {
    if (shortcuts == null || text == null) return Optional.empty();
    boolean slash = text.stripLeading().startsWith("/");
    List<ChatShortcut> all = shortcuts.orderedStream().toList();
    for (ChatShortcut shortcut : all) {
      if (slash != shortcut.slashOnly()) continue;
      if (!slash && (incognito || conversationId == null)) continue;
      Optional<Orchestrator.Turn> turn = shortcut.handle(userId, conversationId, text, context);
      if (turn.isPresent()) return turn;
    }
    return Optional.empty();
  }

  @Override
  public JobDto job(UUID userId, UUID jobId, int afterSeq) {
    Active running = active.get(jobId);
    if (running != null && running.incognito()) {
      if (!running.userId().equals(userId)) throw new NotFoundException("Job", jobId);
      String status = !running.reply().isDone() ? ChatJobEntity.RUNNING
          : running.reply().isCompletedExceptionally() ? ChatJobEntity.FAILED : ChatJobEntity.COMPLETED;
      return new JobDto(jobId, null, "chat", running.title(), null, status, null, null,
          running.startedAt(), null, running.recorder().keptAfter(afterSeq),
          running.recorder().partialText());
    }
    ChatJobEntity job = store.job(userId, jobId);
    List<JobEventDto> after = events.findByJobIdAndSeqGreaterThanOrderBySeqAsc(jobId, afterSeq).stream()
        .map(e -> new JobEventDto(e.getSeq(), e.getType(), e.getAgentId(), e.getAgentName(),
            e.getPayload(), e.getAt()))
        .toList();
    return toDto(job, after, running == null ? null : running.recorder().partialText());
  }

  @Override
  public List<JobDto> jobs(UUID userId, UUID conversationId) {
    return store.jobs(userId, conversationId).stream()
        .map(j -> toDto(j, List.of(), null))
        .toList();
  }

  @Override
  public void cancel(UUID userId, UUID jobId) {
    Active running = active.get(jobId);
    if (running == null) {
      if (!active.containsKey(jobId)) store.job(userId, jobId); // 404 for someone else's job
      return;
    }
    if (!running.userId().equals(userId)) throw new NotFoundException("Job", jobId);
    running.recorder().cancel();
  }

  private static JobDto toDto(ChatJobEntity j, List<JobEventDto> events, String partial) {
    return new JobDto(j.getId(), j.getConversationId(), j.getOrigin(), j.getTitle(), j.getSummary(),
        j.getStatus(), j.getUserMessageId(), j.getAssistantMessageId(), j.getStartedAt(),
        j.getFinishedAt(), events, partial);
  }

  /** What the job fetched, as the summaries the Activity trail already shows, never raw payloads. */
  static List<OutputLearner.Finding> findings(List<JobEventDto> events) {
    List<OutputLearner.Finding> out = new java.util.ArrayList<>();
    for (JobEventDto e : events) {
      if (ActivityTypes.OUTPUT.equals(e.type())) {
        out.add(new OutputLearner.Finding(e.agentId(), e.agentName(),
            e.payload().path("service").asText(null), e.payload().path("text").asText("")));
      } else if (ActivityTypes.AGENT_MESSAGE.equals(e.type())
          && "answer".equals(e.payload().path("kind").asText())) {
        String text = e.payload().path("text").asText("");
        out.add(new OutputLearner.Finding(e.agentId(), e.agentName(), null,
            text.length() <= 2000 ? text : text.substring(0, 2000)));
      }
    }
    // Only what a service returned is new information; a specialist answering from memory is not.
    return out.stream().anyMatch(f -> f.service() != null) ? out : List.of();
  }

  /** A reply already given, for a retried send that arrives after its turn finished. */
  private AssistantReply replyFor(TurnRef ref) {
    return new AssistantReply(ref.conversationId(), ref.assistantMessageId(),
        store.content(ref.assistantMessageId()), List.of());
  }

  private static List<AssistantReply.Contribution> contributors(Orchestrator.Turn turn) {
    return turn.delegations().stream()
        .map(d -> new AssistantReply.Contribution(d.agentId(), d.agentName(), d.task()))
        .toList();
  }

  private static List<Msg> prepend(Msg first, List<Msg> rest) {
    List<Msg> all = new java.util.ArrayList<>(rest.size() + 1);
    all.add(first);
    all.addAll(rest);
    return all;
  }

  /** The reply with what the thread tools asked the screen to show (a new thread, a hand-back). */
  private static Orchestrator.Turn withThreadActions(Orchestrator.Turn turn, ChatScope.Scope scope) {
    List<UiAction> recorded = ChatScope.actions(scope);
    if (recorded.isEmpty()) return turn;
    List<UiAction> all = new java.util.ArrayList<>(turn.actions());
    all.addAll(recorded);
    return new Orchestrator.Turn(turn.text(), turn.delegations(), all, turn.inputTokens(),
        turn.outputTokens());
  }

  /**
   * Sign-in links the job's tools handed back, as a card of steps with buttons on the reply. A
   * link already on a card the agent made is left there.
   */
  public static Orchestrator.Turn withSignInSteps(Orchestrator.Turn turn, List<JobEventDto> events) {
    java.util.Set<String> shown = new java.util.HashSet<>();
    turn.actions().forEach(a -> shown.addAll(UserSteps.urls(a)));
    java.util.Map<String, UserSteps.SignInLink> links = new java.util.LinkedHashMap<>();
    for (JobEventDto e : events) {
      if (!ActivityTypes.SIGN_IN_LINK.equals(e.type())) continue;
      String url = e.payload().path("url").asText("");
      if (url.isEmpty() || shown.contains(url)) continue;
      links.putIfAbsent(url, new UserSteps.SignInLink(url, e.payload().path("service").asText("the service")));
    }
    // Connectors that lost their sign-in on the way: each opens its page in the app.
    java.util.Map<String, UserSteps.Reconnect> reconnect = new java.util.LinkedHashMap<>();
    for (JobEventDto e : events) {
      if (!ActivityTypes.CONNECTOR_SIGN_IN.equals(e.type())) continue;
      String path = e.payload().path("path").asText("");
      if (!path.startsWith("/connectors/")) continue;
      reconnect.putIfAbsent(path, new UserSteps.Reconnect(e.payload().path("name").asText("A connector"), path));
    }
    if (links.isEmpty() && reconnect.isEmpty()) return turn;
    List<UiAction> all = new java.util.ArrayList<>(turn.actions());
    if (!links.isEmpty()) {
      all.add(UserSteps.signInCard(List.copyOf(links.values()).subList(0, Math.min(links.size(), 3))));
    }
    if (!reconnect.isEmpty()) {
      all.add(UserSteps.reconnectCard(List.copyOf(reconnect.values()).subList(0, Math.min(reconnect.size(), 3))));
    }
    return new Orchestrator.Turn(turn.text(), turn.delegations(), all, turn.inputTokens(),
        turn.outputTokens());
  }

  /** What the client needs to redraw this reply exactly as it looked live. */
  private static ObjectNode metadata(TurnRef ref, AssistantReply answer) {
    ObjectNode meta = Json.obj();
    meta.put("jobId", ref.jobId().toString());
    meta.set("contributors", Json.toNode(answer.contributors()));
    ArrayNode actions = meta.putArray("actions");
    for (UiAction action : answer.actions()) actions.add(Json.toNode(action));
    return meta;
  }

  private static com.jizza.engine.api.activity.ActivityEvent event(
      String type, java.util.function.Consumer<ObjectNode> payload) {
    ObjectNode node = Json.obj();
    payload.accept(node);
    return new com.jizza.engine.api.activity.ActivityEvent(type, null, null, node);
  }

  private void purgeIncognito() {
    Instant cutoff = Instant.now().minus(INCOGNITO_RETENTION);
    active.entrySet().removeIf(e -> e.getValue().incognito() && e.getValue().reply().isDone()
        && e.getValue().startedAt().isBefore(cutoff));
  }

  @jakarta.annotation.PreDestroy
  void shutdown() {
    runner.shutdown();
  }

  /** Each agent's own form card, by the action type it puts on a reply. */
  static final java.util.Map<String, String> FORM_AGENTS = java.util.Map.of(
      "finance_form", "finance", "vita_form", "health", "cato_form", "professional");

  /**
   * Agents that already dealt with this message's record rows: the specialist who answered it, and
   * any agent whose form or "saved" chip is on the reply. The memory learner leaves their rows alone.
   */
  static java.util.Set<String> handledAgents(List<com.jizza.engine.api.orchestrator.UiAction> actions,
                                             com.jizza.engine.persistence.entity.AgentEntity answeredBy) {
    java.util.Set<String> out = new java.util.HashSet<>();
    if (answeredBy != null && answeredBy.getKey() != null && !answeredBy.isOrchestrator()) {
      out.add(answeredBy.getKey().toLowerCase(java.util.Locale.ROOT));
    }
    if (actions != null) {
      for (var a : actions) {
        String agent = FORM_AGENTS.get(a.type());
        if (agent != null) out.add(agent);
        if (com.jizza.engine.api.structure.Structures.SAVED_ACTION.equals(a.type()) && a.payload() != null) {
          String key = a.payload().path("agentKey").asText("");
          if (!key.isBlank()) out.add(key);
        }
      }
    }
    return out;
  }

}
