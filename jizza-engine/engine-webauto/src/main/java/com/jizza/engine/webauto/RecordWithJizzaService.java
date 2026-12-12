package com.jizza.engine.webauto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.crypto.EncryptionService;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.enums.ModelTier;
import com.jizza.engine.api.error.ConflictException;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.llm.CostAccountant;
import com.jizza.engine.api.llm.LlmCallContext;
import com.jizza.engine.api.llm.LlmClient;
import com.jizza.engine.api.llm.LlmResponse;
import com.jizza.engine.api.llm.Msg;
import com.jizza.engine.api.storage.StorageProvider;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.webauto.RecordWithJizza;
import com.jizza.engine.persistence.entity.DeviceFileEntity;
import com.jizza.engine.persistence.entity.WebRecordingEntity;
import com.jizza.engine.persistence.entity.WebRecordingMediaEntity;
import com.jizza.engine.persistence.entity.WebRecordingSuggestionEntity;
import com.jizza.engine.persistence.repository.DeviceFileRepository;
import com.jizza.engine.persistence.repository.WebRecordingMediaRepository;
import com.jizza.engine.persistence.repository.WebRecordingRepository;
import com.jizza.engine.persistence.repository.WebRecordingSuggestionRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Record with Jizza (see {@link RecordWithJizza}): keeps the video and pictures a browser sends,
 * asks the AI once for workflows built from the recorded steps (checked by {@link
 * JizzaSuggestions}), makes each one a draft in review, and records in Activity what the AI
 * suggested and what the person approved. The files are deleted once every suggestion is decided,
 * when the recording is discarded, or when they are a week old.
 *
 * <p>Turned on with {@code jizza.webauto.record-with-jizza.enabled}. Typed values of sensitive
 * fields never reach here, and nothing here logs step contents.
 */
@Service
public class RecordWithJizzaService implements RecordWithJizza {

  private static final Logger log = LoggerFactory.getLogger(RecordWithJizzaService.class);

  static final String SOURCE = "jizza";
  static final String SUGGESTION = "jizza-suggestion";
  static final String PURPOSE = "webauto:record-with-jizza";

  static final String WAITING = "waiting";
  static final String RECEIVED = "received";
  static final String ANALYSING = "analysing";
  static final String READY = "ready";
  static final String EMPTY = "empty";
  static final String FAILED = "failed";
  static final String STEPS_ONLY = "steps_only";
  static final String DISCARDED = "discarded";
  static final String DELETED = "deleted";
  private static final Set<String> NO_FILES = Set.of(DELETED, STEPS_ONLY, DISCARDED);

  static final int MAX_SEGMENTS = 400;
  static final int MAX_FRAMES = 1000;
  static final int WINDOW_STEPS = 30;
  static final int MAX_IMAGES = 60;

  private final boolean enabled;
  private final int maxMinutes;
  private final long maxBytes;
  private final Duration retention;
  private final ModelTier tier;
  private final double costCap;
  private final WebRecordingRepository recordings;
  private final WebRecordingMediaRepository media;
  private final WebRecordingSuggestionRepository suggestions;
  private final DeviceFileRepository files;
  private final StorageProvider storage;
  private final EncryptionService encryption;
  private final ObjectProvider<RecordingService> recorder;
  private final ObjectProvider<LlmClient> llm;
  private final ObjectProvider<CostAccountant> costs;
  private final ObjectProvider<AuditLog> audit;
  private final TransactionTemplate tx;
  /** Runs the analysis; a test can make it run at once. */
  private java.util.function.Consumer<Runnable> background =
      job -> Thread.ofVirtual().name("record-with-jizza").start(job);

  public RecordWithJizzaService(
      @Value("${jizza.webauto.record-with-jizza.enabled:false}") boolean enabled,
      @Value("${jizza.webauto.record-with-jizza.max-minutes:15}") int maxMinutes,
      @Value("${jizza.webauto.record-with-jizza.max-bytes:157286400}") long maxBytes,
      @Value("${jizza.webauto.record-with-jizza.retention:P7D}") Duration retention,
      @Value("${jizza.webauto.record-with-jizza.tier:STANDARD}") ModelTier tier,
      @Value("${jizza.webauto.record-with-jizza.cost-cap:1.5}") double costCap,
      WebRecordingRepository recordings, WebRecordingMediaRepository media,
      WebRecordingSuggestionRepository suggestions, DeviceFileRepository files,
      StorageProvider storage, EncryptionService encryption,
      ObjectProvider<RecordingService> recorder, ObjectProvider<LlmClient> llm,
      ObjectProvider<CostAccountant> costs, ObjectProvider<AuditLog> audit,
      PlatformTransactionManager transactions) {
    this.enabled = enabled;
    this.maxMinutes = Math.max(1, Math.min(30, maxMinutes));
    this.maxBytes = maxBytes;
    this.retention = retention;
    this.tier = tier;
    this.costCap = costCap;
    this.recordings = recordings;
    this.media = media;
    this.suggestions = suggestions;
    this.files = files;
    this.storage = storage;
    this.encryption = encryption;
    this.recorder = recorder;
    this.llm = llm;
    this.costs = costs;
    this.audit = audit;
    this.tx = new TransactionTemplate(transactions);
  }

  void runInBackgroundWith(java.util.function.Consumer<Runnable> runner) {
    this.background = runner;
  }

  boolean enabled() {
    return enabled;
  }

  int maxMinutes() {
    return maxMinutes;
  }

  ObjectNode commandInput() {
    return Json.obj().put("video", true).put("maxMinutes", maxMinutes).put("maxBytes", maxBytes);
  }

  /** The recording itself, then sending: the files must arrive while the command still runs. */
  Duration commandTimeout() {
    return Duration.ofMinutes(maxMinutes + 16L);
  }

  @Override
  public Status status() {
    return new Status(enabled, maxMinutes);
  }

  // ---- from the recorder -------------------------------------------------------------------

  void created(WebRecordingEntity recording) {
    WebRecordingMediaEntity row = new WebRecordingMediaEntity();
    row.setRecordingId(recording.getId());
    row.setOwnerId(recording.getOwnerId());
    row.setStatus(WAITING);
    row.setMaxMinutes(maxMinutes);
    row.setSegments(Json.mapper().createArrayNode());
    row.setFrames(Json.mapper().createArrayNode());
    row.setCut(Json.mapper().createArrayNode());
    row.setHidden(Json.mapper().createArrayNode());
    row.setCreatedAt(Instant.now());
    row.setExpiresAt(Instant.now().plus(retention));
    media.save(row);
  }

  String statusOf(UUID recordingId) {
    return media.findById(recordingId).map(WebRecordingMediaEntity::getStatus).orElse(null);
  }

  /**
   * The browser's {@code browser.recording.media} event: the video segments and pictures it
   * uploaded, or that the person sent none. Taken once, only for files of the recording's own
   * command and browser; the analysis starts after this commits.
   */
  void received(WebRecordingEntity recording, JsonNode data) {
    WebRecordingMediaEntity row = media.lockById(recording.getId()).orElse(null);
    if (row == null || !WAITING.equals(row.getStatus())) {
      log.info("Dropped media for recording {}: nothing waiting for it", recording.getId());
      return;
    }
    // The video was held the whole time (a password page, say): there is nothing to look at.
    boolean noSegments = !data.path("segments").isArray() || data.path("segments").isEmpty();
    if (!data.path("video").asBoolean(false) || noSegments) {
      String reason = data.path("reason").asText("steps-only");
      row.setStatus("discarded".equals(reason) ? DISCARDED : STEPS_ONLY);
      row.setReason("discarded".equals(reason) ? "discarded" : "steps-only");
      row.setReceivedAt(Instant.now());
      media.save(row);
      return;
    }
    Map<UUID, DeviceFileEntity> mine = new HashMap<>();
    if (recording.getCommandId() != null) {
      for (DeviceFileEntity f : files.findByCommandIdOrderByCreatedAtAsc(recording.getCommandId())) {
        if (recording.getDeviceId().equals(f.getDeviceId())) mine.put(f.getId(), f);
      }
    }
    try {
      ArrayNode segments = segments(data.path("segments"), mine);
      long bytes = 0;
      for (JsonNode s : segments) bytes += s.path("bytes").asLong();
      if (bytes > maxBytes) throw new ValidationException("The video is larger than allowed");
      ArrayNode frames = frames(data.path("frames"), mine, recording);
      row.setSegments(segments);
      row.setFrames(frames);
      row.setVideoBytes(bytes);
      long duration = data.path("durationMs").asLong(0);
      if (duration <= 0 && !segments.isEmpty()) duration = segments.get(segments.size() - 1).path("endMs").asLong();
      row.setDurationMs(Math.min(duration, maxMinutes * 60_000L + 60_000L));
      row.setCut(ranges(data.path("cut")));
      row.setHidden(hidden(data.path("hidden")));
      row.setReason(null);
      row.setStatus(RECEIVED);
      row.setReceivedAt(Instant.now());
      media.save(row);
    } catch (ValidationException e) {
      log.info("Media for recording {} refused: {}", recording.getId(), e.getMessage());
      row.setStatus(FAILED);
      row.setErrorKind("media");
      media.save(row);
      return;
    }
    UUID id = recording.getId();
    afterCommit(() -> background.accept(() -> analyse(id)));
  }

  private ArrayNode segments(JsonNode raw, Map<UUID, DeviceFileEntity> mine) {
    ArrayNode out = Json.mapper().createArrayNode();
    if (!raw.isArray() || raw.size() == 0) throw new ValidationException("No video segments");
    if (raw.size() > MAX_SEGMENTS) throw new ValidationException("Too many video segments");
    Set<Integer> seen = new HashSet<>();
    for (JsonNode s : raw) {
      DeviceFileEntity file = owned(s, mine);
      if (!file.getContentType().toLowerCase().startsWith("video/webm")) {
        throw new ValidationException("A video segment is not WebM");
      }
      int idx = s.path("idx").asInt(-1);
      long start = s.path("startMs").asLong(-1);
      long end = s.path("endMs").asLong(-1);
      if (idx < 0 || !seen.add(idx) || start < 0 || end < start) {
        throw new ValidationException("A video segment has no place on the timeline");
      }
      out.addObject().put("idx", idx).put("fileId", file.getId().toString()).put("startMs", start)
          .put("endMs", end).put("bytes", file.getSize());
    }
    List<JsonNode> sorted = new ArrayList<>();
    out.forEach(sorted::add);
    sorted.sort(java.util.Comparator.comparingInt(n -> n.path("idx").asInt()));
    ArrayNode ordered = Json.mapper().createArrayNode();
    sorted.forEach(ordered::add);
    return ordered;
  }

  /** Before-pictures as sent, then the after-pictures each step already has (its page preview). */
  private ArrayNode frames(JsonNode raw, Map<UUID, DeviceFileEntity> mine, WebRecordingEntity recording) {
    ArrayNode out = Json.mapper().createArrayNode();
    if (raw.isArray() && raw.size() > MAX_FRAMES) throw new ValidationException("Too many pictures");
    int idx = 0;
    for (JsonNode f : raw) {
      DeviceFileEntity file = owned(f, mine);
      if (!file.getContentType().toLowerCase().startsWith("image/jpeg")) {
        throw new ValidationException("A picture is not a JPEG");
      }
      ObjectNode frame = out.addObject().put("idx", idx++).put("fileId", file.getId().toString())
          .put("seq", f.path("seq").asInt(-1)).put("kind", "before").put("own", true);
      if (f.path("videoMs").isNumber()) frame.put("videoMs", f.get("videoMs").asLong());
    }
    RecordingService rs = recorder.getIfAvailable();
    if (rs != null) {
      for (ObjectNode step : rs.liveSteps(recording.getId())) {
        String preview = step.path("meta").path("pagePreview").asText("");
        UUID fileId = uuid(preview);
        if (fileId == null || idx >= MAX_FRAMES) continue;
        // The preview id comes from the device: only a picture that same device uploaded is used.
        if (files.findById(fileId).filter(f -> recording.getDeviceId().equals(f.getDeviceId())).isEmpty()) continue;
        ObjectNode frame = out.addObject().put("idx", idx++).put("fileId", fileId.toString())
            .put("seq", step.path("seq").asInt()).put("kind", "after").put("own", false);
        if (step.path("meta").path("videoMs").isNumber()) frame.put("videoMs", step.path("meta").get("videoMs").asLong());
      }
    }
    return out;
  }

  private static DeviceFileEntity owned(JsonNode item, Map<UUID, DeviceFileEntity> mine) {
    UUID id = uuid(item.path("fileId").asText(null));
    DeviceFileEntity file = id == null ? null : mine.get(id);
    if (file == null) throw new ValidationException("A file is not one this recording uploaded");
    return file;
  }

  private static ArrayNode ranges(JsonNode raw) {
    ArrayNode out = Json.mapper().createArrayNode();
    for (JsonNode r : raw) {
      if (out.size() >= 100 || !r.isArray() || r.size() != 2) continue;
      long a = r.get(0).asLong(-1);
      long b = r.get(1).asLong(-1);
      if (a >= 0 && b >= a) out.addArray().add(a).add(b);
    }
    return out;
  }

  /** Hidden boxes as fractions of the page, with the page they were on (no query or fragment). */
  private static ArrayNode hidden(JsonNode raw) {
    ArrayNode out = Json.mapper().createArrayNode();
    for (JsonNode h : raw) {
      if (out.size() >= 100) break;
      String page = h.path("page").asText("");
      int cut = page.indexOf('?');
      if (cut >= 0) page = page.substring(0, cut);
      cut = page.indexOf('#');
      if (cut >= 0) page = page.substring(0, cut);
      if (page.length() > 500) page = page.substring(0, 500);
      double x = h.path("x").asDouble(-1);
      double y = h.path("y").asDouble(-1);
      double w = h.path("w").asDouble(-1);
      double hh = h.path("h").asDouble(-1);
      if (x < 0 || y < 0 || w <= 0 || hh <= 0 || x > 1 || y > 1 || w > 1 || hh > 1) continue;
      out.addObject().put("page", page).put("x", x).put("y", y).put("w", w).put("h", hh);
    }
    return out;
  }

  void discarded(WebRecordingEntity recording) {
    if (SOURCE.equals(recording.getSource())) {
      media.lockById(recording.getId()).ifPresent(this::deleteFiles);
    } else if (SUGGESTION.equals(recording.getSource())) {
      suggestions.findByDraftId(recording.getId()).ifPresent(s -> {
        if (!"open".equals(s.getStatus())) return;
        s.setStatus("dismissed");
        s.setDecidedAt(Instant.now());
        suggestions.save(s);
        cleanUpWhenDecided(s.getRecordingId());
      });
    }
  }

  /**
   * A suggested workflow was saved: Activity keeps what the AI proposed next to what the person
   * approved (actions, labels, review marks; never typed values).
   */
  void approved(Access access, WebRecordingEntity draft, List<JsonNode> live, UUID workflowId) {
    WebRecordingSuggestionEntity s = suggestions.findByDraftId(draft.getId()).orElse(null);
    if (s == null) return;
    s.setStatus("approved");
    s.setWorkflowId(workflowId);
    s.setDecidedAt(Instant.now());
    suggestions.save(s);
    ObjectNode proposal = (ObjectNode) Json.read(encryption.decryptString(s.getProposal()));
    ObjectNode detail = approvalDiff(proposal, live);
    detail.put("recordingId", s.getRecordingId().toString()).put("suggestionId", s.getId().toString())
        .put("workflowId", workflowId.toString());
    AuditLog log = audit.getIfAvailable();
    if (log != null) {
      log.record(access.userId(), ActorType.USER, access.userId(), "webauto.jizza.approved",
          "workflow:" + workflowId, detail);
    }
    cleanUpWhenDecided(s.getRecordingId());
  }

  /** What changed between the AI's proposal and the saved steps, as counts and per-step marks. */
  static ObjectNode approvalDiff(JsonNode proposal, List<JsonNode> live) {
    int proposed = proposal.path("steps").size();
    int accepted = 0;
    int edited = 0;
    int addedKept = 0;
    ArrayNode steps = Json.mapper().createArrayNode();
    for (JsonNode step : live) {
      String review = step.path("meta").path("review").asText("");
      if ("accepted".equals(review)) accepted++;
      if ("edited".equals(review)) edited++;
      String origin = step.path("meta").path("ai").path("origin").asText("person");
      if ("added".equals(origin)) addedKept++;
      steps.addObject().put("action", step.path("action").asText())
          .put("label", JizzaSuggestions.clip(step.path("label").asText("")))
          .put("origin", origin).put("review", review);
    }
    ObjectNode out = Json.obj().put("proposedSteps", proposed).put("savedSteps", live.size())
        .put("accepted", accepted).put("edited", edited)
        .put("removed", Math.max(0, proposed - live.size())).put("addedByJizzaKept", addedKept);
    out.set("steps", steps);
    return out;
  }

  private void cleanUpWhenDecided(UUID recordingId) {
    List<WebRecordingSuggestionEntity> all = suggestions.findByRecordingIdOrderByIdxAsc(recordingId);
    if (all.isEmpty() || all.stream().anyMatch(x -> "open".equals(x.getStatus()))) return;
    media.lockById(recordingId).ifPresent(this::deleteFiles);
  }

  /** The video segments and before-pictures; after-pictures are the steps' own previews. */
  private void deleteFiles(WebRecordingMediaEntity row) {
    if (DELETED.equals(row.getStatus())) return;
    List<JsonNode> owned = new ArrayList<>();
    row.getSegments().forEach(owned::add);
    for (JsonNode f : row.getFrames()) if (f.path("own").asBoolean(false)) owned.add(f);
    for (JsonNode item : owned) {
      UUID id = uuid(item.path("fileId").asText(null));
      if (id == null) continue;
      files.findById(id).ifPresent(f -> {
        try {
          storage.delete(f.getStorageRef());
        } catch (RuntimeException e) {
          log.warn("Could not delete a recording file", e);
        }
        files.delete(f);
      });
    }
    row.setSegments(Json.mapper().createArrayNode());
    ArrayNode kept = Json.mapper().createArrayNode();
    for (JsonNode f : row.getFrames()) if (!f.path("own").asBoolean(false)) kept.add(f);
    row.setFrames(kept);
    row.setStatus(DELETED);
    media.save(row);
  }

  void sweep(Instant now) {
    for (WebRecordingMediaEntity row : media.findByStatusNotInAndExpiresAtBefore(NO_FILES, now)) {
      media.lockById(row.getRecordingId()).ifPresent(this::deleteFiles);
    }
  }

  // ---- the person's side -------------------------------------------------------------------

  @Override
  @Transactional(readOnly = true)
  public Media media(Access access, UUID recordingId) {
    WebRecordingMediaEntity row = mine(access, recordingId);
    List<Segment> segs = new ArrayList<>();
    for (JsonNode s : row.getSegments()) {
      segs.add(new Segment(s.path("idx").asInt(), s.path("startMs").asLong(), s.path("endMs").asLong(),
          s.path("bytes").asLong()));
    }
    List<Frame> frames = new ArrayList<>();
    for (JsonNode f : row.getFrames()) {
      frames.add(new Frame(f.path("idx").asInt(), f.path("seq").asInt(), f.path("kind").asText(),
          f.path("videoMs").isNumber() ? f.get("videoMs").asLong() : null));
    }
    List<Suggestion> list = new ArrayList<>();
    for (WebRecordingSuggestionEntity s : suggestions.findByRecordingIdOrderByIdxAsc(recordingId)) {
      JsonNode p = Json.read(encryption.decryptString(s.getProposal()));
      List<String> inputs = new ArrayList<>();
      p.path("inputs").forEach(i -> inputs.add(i.asText()));
      list.add(new Suggestion(s.getId(), s.getIdx(), s.getName(), p.path("purpose").asText(null),
          s.getDraftId(), s.getStatus(), s.getWorkflowId(), p.path("steps").size(),
          p.path("flagged").asInt(), p.path("added").asInt(), p.path("unmapped").asInt(), inputs,
          p.path("fromMs").isNumber() ? p.get("fromMs").asLong() : null,
          p.path("toMs").isNumber() ? p.get("toMs").asLong() : null));
    }
    List<LeftOut> leftOut = new ArrayList<>();
    if (row.getAnalysis() != null) {
      for (JsonNode l : row.getAnalysis().path("leftOut")) {
        leftOut.add(new LeftOut(l.path("when").asText(""), l.path("what").asText("")));
      }
    }
    return new Media(recordingId, row.getStatus(), row.getMaxMinutes(), row.getDurationMs(),
        row.getVideoBytes(), segs, frames, row.getCut(), row.getHidden(), row.getReason(),
        row.getErrorKind(), errorMessage(row.getErrorKind()), row.getCostUnits(), row.getModel(),
        list, leftOut, row.getReceivedAt(), row.getAnalysedAt(), row.getExpiresAt());
  }

  static String errorMessage(String kind) {
    if (kind == null) return null;
    return switch (kind) {
      case "budget" -> "Today's AI budget is used up. Try again after it resets, or raise it in "
          + "Settings › Spending.";
      case "no-model" -> "No AI model is connected. Connect one in Settings › AI models.";
      case "unreadable" -> "The AI's answer didn't pass Jizza's checks twice. Try once more, or "
          + "review the steps as a normal recording.";
      case "refused" -> "The request was stopped because it looked like it held a password or key. "
          + "Review the steps as a normal recording.";
      case "media" -> "The video or pictures couldn't be used. Review the steps as a normal recording.";
      case "too-costly" -> "This recording would cost more than one recording may. Review the steps "
          + "as a normal recording, or record a shorter task.";
      default -> "Something went wrong while suggesting workflows. Try again, or review the steps "
          + "as a normal recording.";
    };
  }

  @Override
  @Transactional(readOnly = true)
  public byte[] segment(Access access, UUID recordingId, int idx) {
    WebRecordingMediaEntity row = mine(access, recordingId);
    for (JsonNode s : row.getSegments()) {
      if (s.path("idx").asInt(-1) == idx) return bytes(s.path("fileId").asText(null), deviceOf(recordingId));
    }
    throw new NotFoundException("Video segment", idx);
  }

  @Override
  @Transactional(readOnly = true)
  public byte[] frame(Access access, UUID recordingId, int idx) {
    WebRecordingMediaEntity row = mine(access, recordingId);
    for (JsonNode f : row.getFrames()) {
      if (f.path("idx").asInt(-1) == idx) return bytes(f.path("fileId").asText(null), deviceOf(recordingId));
    }
    throw new NotFoundException("Picture", idx);
  }

  private UUID deviceOf(UUID recordingId) {
    return recordings.findById(recordingId).map(WebRecordingEntity::getDeviceId)
        .orElseThrow(() -> new NotFoundException("Recording", recordingId));
  }

  /** A file's bytes, only if the recording's own device uploaded it. */
  private byte[] bytes(String fileId, UUID deviceId) {
    UUID id = uuid(fileId);
    DeviceFileEntity file = id == null ? null : files.findById(id).orElse(null);
    if (file == null || deviceId == null || !deviceId.equals(file.getDeviceId())) {
      throw new NotFoundException("File", fileId);
    }
    return encryption.decrypt(storage.get(file.getStorageRef()));
  }

  @Override
  public Media analyse(Access access, UUID recordingId) {
    WebRecordingMediaEntity row = mine(access, recordingId);
    if (!Set.of(RECEIVED, FAILED, EMPTY).contains(row.getStatus()) || row.getSegments().isEmpty()) {
      throw new ConflictException("There is nothing to suggest from here");
    }
    CostAccountant accountant = costs.getIfAvailable();
    if (accountant != null && !accountant.withinBudget(access.userId())) {
      throw new ValidationException(errorMessage("budget"));
    }
    background.accept(() -> analyse(recordingId));
    return media(access, recordingId);
  }

  @Override
  @Transactional
  public Media dismiss(Access access, UUID recordingId, UUID suggestionId) {
    mine(access, recordingId);
    WebRecordingSuggestionEntity s = suggestions.findById(suggestionId)
        .filter(x -> x.getRecordingId().equals(recordingId))
        .orElseThrow(() -> new NotFoundException("Suggestion", suggestionId));
    if ("open".equals(s.getStatus())) {
      if (s.getDraftId() != null) {
        RecordingService rs = recorder.getIfAvailable();
        if (rs != null) rs.discardDraft(s.getDraftId());
      }
      s.setStatus("dismissed");
      s.setDecidedAt(Instant.now());
      suggestions.save(s);
      cleanUpWhenDecided(recordingId);
    }
    return media(access, recordingId);
  }

  private WebRecordingMediaEntity mine(Access access, UUID recordingId) {
    WebRecordingMediaEntity row = media.findById(recordingId)
        .filter(m -> m.getOwnerId().equals(access.userId()))
        .orElseThrow(() -> new NotFoundException("Recording", recordingId));
    if (!enabled) throw new NotFoundException("Recording", recordingId);
    return row;
  }

  // ---- the AI, once ------------------------------------------------------------------------

  /** Runs outside any request: claims the media, asks the AI, then makes the drafts. */
  void analyse(UUID recordingId) {
    Prepared prepared = tx.execute(status -> prepare(recordingId));
    if (prepared == null) return;
    LlmClient client = llm.getIfAvailable();
    if (client == null) {
      fail(recordingId, "no-model");
      return;
    }
    String model = client.modelFor(tier);
    CostAccountant accountant = costs.getIfAvailable();
    List<JsonNode> answers = new ArrayList<>();
    double cost = 0;
    String failure = null;
    for (List<ObjectNode> window : windows(prepared.steps)) {
      if (accountant != null && !accountant.withinBudget(prepared.ownerId)) {
        failure = "budget";
        break;
      }
      if (cost > costCap) {
        failure = "too-costly";
        break;
      }
      List<Msg.Image> images = images(prepared, window);
      JsonNode answer = null;
      for (int attempt = 0; attempt < 2 && answer == null; attempt++) {
        String prompt = JizzaSuggestions.stepLog(window)
            + (attempt == 0 ? "" : "\nYour last answer was not one JSON object as described. "
                + "Answer again with only the JSON object.");
        try {
          LlmResponse response = LlmCallContext.run(prepared.ownerId, null,
              () -> client.complete(model,
                  List.of(Msg.system(JizzaSuggestions.SYSTEM), Msg.userWithImages(prompt, images)),
                  List.of()));
          if (accountant != null) {
            accountant.record(prepared.ownerId, model, response, PURPOSE);
            cost += accountant.costOf(prepared.ownerId, model, response);
          }
          answer = JizzaSuggestions.parse(response.text());
        } catch (com.jizza.engine.api.error.JizzaException e) {
          failure = "secret-leak-prevented".equals(e.type()) ? "refused" : "error";
          log.info("Record with Jizza: the model call failed for {}: {}", recordingId, e.type());
          break;
        } catch (RuntimeException e) {
          failure = "error";
          log.warn("Record with Jizza: the model call failed for {}", recordingId, e);
          break;
        }
      }
      if (failure != null) break;
      if (answer == null) {
        failure = "unreadable";
        break;
      }
      answers.add(answer);
    }
    double spent = cost;
    if (failure != null) {
      String kind = failure;
      tx.executeWithoutResult(status -> finishFailed(recordingId, kind, model, spent));
      return;
    }
    tx.executeWithoutResult(status -> finish(recordingId, prepared, answers, model, spent));
  }

  record Prepared(UUID ownerId, WebRecordingEntity recording, List<ObjectNode> steps,
                  List<JsonNode> frames) {}

  private Prepared prepare(UUID recordingId) {
    WebRecordingMediaEntity row = media.lockById(recordingId).orElse(null);
    if (row == null || !Set.of(RECEIVED, FAILED, EMPTY).contains(row.getStatus())) return null;
    WebRecordingEntity recording = recordings.findById(recordingId).orElse(null);
    RecordingService rs = recorder.getIfAvailable();
    if (recording == null || rs == null) return null;
    row.setStatus(ANALYSING);
    row.setErrorKind(null);
    media.save(row);
    List<JsonNode> frames = new ArrayList<>();
    row.getFrames().forEach(frames::add);
    return new Prepared(row.getOwnerId(), recording, rs.liveSteps(recordingId), frames);
  }

  static List<List<ObjectNode>> windows(List<ObjectNode> steps) {
    List<List<ObjectNode>> out = new ArrayList<>();
    for (int i = 0; i < steps.size(); i += WINDOW_STEPS) {
      out.add(steps.subList(i, Math.min(steps.size(), i + WINDOW_STEPS)));
    }
    if (out.isEmpty()) out.add(List.of());
    return out;
  }

  /** At most two pictures per step (before, after), labelled with the step they belong to. */
  private List<Msg.Image> images(Prepared prepared, List<ObjectNode> window) {
    Set<Integer> seqs = new HashSet<>();
    window.forEach(s -> seqs.add(s.path("seq").asInt()));
    List<Msg.Image> out = new ArrayList<>();
    for (JsonNode f : prepared.frames) {
      if (out.size() >= MAX_IMAGES) break;
      int seq = f.path("seq").asInt(-1);
      if (!seqs.contains(seq)) continue;
      try {
        byte[] data = bytes(f.path("fileId").asText(null), prepared.recording.getDeviceId());
        out.add(new Msg.Image("image/jpeg", data,
            "Picture " + f.path("kind").asText() + " step #" + seq + ":"));
      } catch (RuntimeException e) {
        log.debug("A picture of recording {} could not be read", prepared.recording.getId());
      }
    }
    return out;
  }

  private void finish(UUID recordingId, Prepared prepared, List<JsonNode> answers, String model,
                      double cost) {
    WebRecordingMediaEntity row = media.lockById(recordingId).orElse(null);
    RecordingService rs = recorder.getIfAvailable();
    if (row == null || rs == null) return;
    ArrayNode leftOut = Json.mapper().createArrayNode();
    List<JizzaSuggestions.Built> built = new ArrayList<>();
    for (JsonNode answer : answers) {
      JizzaSuggestions.Result result = JizzaSuggestions.build(answer, prepared.steps);
      built.addAll(result.workflows());
      result.leftOut().forEach(leftOut::add);
    }
    if (built.size() > JizzaSuggestions.MAX_WORKFLOWS) {
      built = built.subList(0, JizzaSuggestions.MAX_WORKFLOWS);
    }
    int idx = suggestions.findByRecordingIdOrderByIdxAsc(recordingId).stream()
        .mapToInt(WebRecordingSuggestionEntity::getIdx).max().orElse(-1) + 1;
    ArrayNode audited = Json.mapper().createArrayNode();
    for (JizzaSuggestions.Built b : built) {
      UUID suggestionId = UUID.randomUUID();
      UUID draftId = rs.suggestionDraft(prepared.recording, b.name(), b.startUrl(),
          b.steps().stream().map(ObjectNode::deepCopy).toList(), suggestionId);
      ObjectNode proposal = Json.obj().put("name", b.name()).put("purpose", b.purpose())
          .put("flagged", b.flagged()).put("added", b.added()).put("unmapped", b.unmapped());
      if (b.fromMs() != null) proposal.put("fromMs", b.fromMs());
      if (b.toMs() != null) proposal.put("toMs", b.toMs());
      ArrayNode inputs = proposal.putArray("inputs");
      b.inputs().forEach(inputs::add);
      ArrayNode steps = proposal.putArray("steps");
      b.steps().forEach(steps::add);
      WebRecordingSuggestionEntity s = new WebRecordingSuggestionEntity();
      s.setId(suggestionId);
      s.setRecordingId(recordingId);
      s.setOwnerId(prepared.ownerId);
      s.setIdx(idx++);
      s.setName(b.name());
      s.setDraftId(draftId);
      s.setProposal(encryption.encryptString(Json.write(proposal)));
      s.setStatus("open");
      s.setCreatedAt(Instant.now());
      suggestions.save(s);
      audited.addObject().put("suggestionId", s.getId().toString()).put("name", b.name())
          .put("steps", b.steps().size()).put("added", b.added()).put("unmapped", b.unmapped())
          .put("proposalHash", sha256(Json.write(proposal)));
    }
    ObjectNode analysis = Json.obj().put("stepCount", prepared.steps.size())
        .put("windows", answers.size());
    analysis.set("leftOut", leftOut);
    row.setAnalysis(analysis);
    row.setModel(model);
    row.setCostUnits(BigDecimal.valueOf(cost).setScale(6, RoundingMode.HALF_UP));
    row.setAnalysedAt(Instant.now());
    row.setStatus(built.isEmpty() ? EMPTY : READY);
    media.save(row);
    AuditLog log = audit.getIfAvailable();
    if (log != null) {
      ObjectNode detail = Json.obj().put("recordingId", recordingId.toString()).put("model", model)
          .put("costUnits", cost);
      detail.set("suggestions", audited);
      log.record(prepared.ownerId, ActorType.AGENT, null, "webauto.jizza.suggested",
          "recording:" + recordingId, detail);
    }
  }

  private void fail(UUID recordingId, String kind) {
    tx.executeWithoutResult(status -> finishFailed(recordingId, kind, null, 0));
  }

  private void finishFailed(UUID recordingId, String kind, String model, double cost) {
    media.lockById(recordingId).ifPresent(row -> {
      row.setStatus(FAILED);
      row.setErrorKind(kind);
      if (model != null) row.setModel(model);
      row.setCostUnits(BigDecimal.valueOf(cost).setScale(6, RoundingMode.HALF_UP));
      row.setAnalysedAt(Instant.now());
      media.save(row);
    });
  }

  // ---- account export and delete -----------------------------------------------------------

  @Override
  @Transactional(readOnly = true)
  public ObjectNode exportFor(UUID userId) {
    ObjectNode out = Json.obj();
    ArrayNode list = out.putArray("recordings");
    for (WebRecordingMediaEntity row : media.findByOwnerId(userId)) {
      ObjectNode r = list.addObject().put("recordingId", row.getRecordingId().toString())
          .put("status", row.getStatus()).put("videoBytes", row.getVideoBytes())
          .put("videoSegments", row.getSegments().size()).put("pictures", row.getFrames().size())
          .put("createdAt", String.valueOf(row.getCreatedAt()))
          .put("filesKeptUntil", String.valueOf(row.getExpiresAt()));
      recordings.findById(row.getRecordingId()).ifPresent(rec -> r.put("name", rec.getName()));
      if (row.getDurationMs() != null) r.put("durationMs", row.getDurationMs());
      if (row.getModel() != null) r.put("model", row.getModel());
      if (row.getCostUnits() != null) r.put("costUnits", row.getCostUnits());
      r.set("hidden", row.getHidden());
      r.set("cut", row.getCut());
      ArrayNode sugg = r.putArray("suggestions");
      for (WebRecordingSuggestionEntity s : suggestions.findByRecordingIdOrderByIdxAsc(row.getRecordingId())) {
        ObjectNode n = sugg.addObject().put("name", s.getName()).put("status", s.getStatus());
        if (s.getWorkflowId() != null) n.put("workflowId", s.getWorkflowId().toString());
        if (s.getDecidedAt() != null) n.put("decidedAt", s.getDecidedAt().toString());
        ArrayNode steps = n.putArray("proposedSteps");
        JsonNode p = Json.read(encryption.decryptString(s.getProposal()));
        for (JsonNode step : p.path("steps")) {
          steps.addObject().put("action", step.path("action").asText())
              .put("label", step.path("label").asText(""))
              .put("origin", step.path("meta").path("ai").path("origin").asText(""));
        }
      }
    }
    out.put("note", "Videos and pictures are not included; they are deleted within "
        + retention.toDays() + " days of being sent.");
    return out;
  }

  @Override
  @Transactional
  public void deleteAllFor(UUID userId) {
    for (WebRecordingMediaEntity row : media.findByOwnerId(userId)) {
      media.lockById(row.getRecordingId()).ifPresent(this::deleteFiles);
    }
    // Every other file this person's browsers and devices uploaded (step previews among them).
    for (DeviceFileEntity f : files.findAllOwnedBy(userId)) {
      try {
        storage.delete(f.getStorageRef());
      } catch (RuntimeException e) {
        log.warn("Could not delete a device file of a deleted account", e);
      }
      files.delete(f);
    }
  }

  // ---- helpers -----------------------------------------------------------------------------

  private static void afterCommit(Runnable job) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override
        public void afterCommit() {
          job.run();
        }
      });
    } else {
      job.run();
    }
  }

  private static String sha256(String text) {
    try {
      byte[] d = java.security.MessageDigest.getInstance("SHA-256")
          .digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
      return java.util.HexFormat.of().formatHex(d);
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  static UUID uuid(String text) {
    try {
      return text == null || text.isBlank() ? null : UUID.fromString(text);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  Optional<WebRecordingMediaEntity> row(UUID recordingId) {
    return media.findById(recordingId);
  }
}
