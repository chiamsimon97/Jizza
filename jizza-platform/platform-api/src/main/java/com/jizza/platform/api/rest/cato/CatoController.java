package com.jizza.platform.api.rest.cato;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.security.session.CurrentUser;
import com.jizza.platform.usecase.cato.config.CatoConfigService;
import com.jizza.platform.usecase.cato.home.CatoHomeUseCase;
import com.jizza.platform.usecase.cato.insights.CatoInsightsUseCase;
import com.jizza.platform.usecase.cato.records.CatoRecordsUseCase;
import com.jizza.platform.usecase.cato.records.CatoTable;
import com.jizza.platform.usecase.cato.jobs.CatoCvService;
import com.jizza.platform.usecase.cato.jobs.CatoDocumentUseCase;
import com.jizza.platform.usecase.cato.jobs.CatoPrepService;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * Cato's Work record (spec 4.1), behind the professional switch: while it is off none of these
 * routes exist and the Work page stays hidden.
 */
@RestController
@AuthenticatedOnly
@RequestMapping("/api/cato")
@ConditionalOnProperty(name = "jizza.professional.enabled", havingValue = "true")
public class CatoController {

  private final CatoRecordsUseCase records;
  private final CatoHomeUseCase home;
  private final CatoInsightsUseCase insights;
  private final CatoConfigService config;
  private final CatoCvService cv;
  private final CatoPrepService prep;
  private final CatoDocumentUseCase documents;
  private com.jizza.platform.usecase.cato.people.CatoMeetingService meetings;
  private com.jizza.platform.usecase.cato.imports.CatoImportService imports;

  @org.springframework.beans.factory.annotation.Autowired
  public void setImports(com.jizza.platform.usecase.cato.imports.CatoImportService imports) {
    this.imports = imports;
  }

  @org.springframework.beans.factory.annotation.Autowired
  public void setMeetings(com.jizza.platform.usecase.cato.people.CatoMeetingService meetings) {
    this.meetings = meetings;
  }

  public CatoController(CatoRecordsUseCase records, CatoHomeUseCase home, CatoInsightsUseCase insights,
                        CatoConfigService config, CatoCvService cv, CatoPrepService prep,
                        CatoDocumentUseCase documents) {
    this.cv = cv;
    this.prep = prep;
    this.documents = documents;
    this.records = records;
    this.home = home;
    this.insights = insights;
    this.config = config;
  }

  public record CatoStatus(boolean enabled) {}

  /** What the client needs to show the Work page. */
  @GetMapping("/status")
  public CatoStatus status() {
    return new CatoStatus(true);
  }

  /** Each list's form: its fields, labels and choices (the same checks the server makes). */
  @GetMapping("/forms")
  public ObjectNode forms() {
    ObjectNode out = com.jizza.engine.api.util.Json.obj();
    for (CatoTable t : CatoTable.values()) {
      out.putObject(t.path).put("label", t.label).put("noun", t.noun).put("single", t.single)
          .set("fields", com.jizza.platform.usecase.cato.structure.CatoWriter.fieldsOf(t));
    }
    return out;
  }

  @GetMapping("/home")
  public ObjectNode home() {
    return home.home(CurrentUser.userId());
  }

  @GetMapping("/profile")
  public ObjectNode profile() {
    return records.profile(CurrentUser.userId());
  }

  @PutMapping("/profile")
  public ObjectNode putProfile(@RequestBody JsonNode body) {
    return records.putProfile(CurrentUser.userId(), body, "manual", null);
  }

  @PutMapping("/setup-marks")
  public ObjectNode setupMarks(@RequestBody JsonNode body) {
    return home.setupMarks(CurrentUser.userId(), body);
  }

  /** Years per skill from the jobs and projects that list it, overlaps counted once (spec 5.1). */
  @GetMapping("/skills-map")
  public ObjectNode skillsMap() {
    return insights.skillsMap(CurrentUser.userId());
  }

  /** What a goal needs against what the record shows (spec 5.2). */
  @GetMapping("/goals/{id}/gap")
  public ObjectNode gap(@PathVariable UUID id) {
    return insights.gap(CurrentUser.userId(), id);
  }

  /** The appraisal pack for a period, yyyy-mm-dd to yyyy-mm-dd (spec 5.4). */
  @GetMapping("/appraisal")
  public ObjectNode appraisal(@RequestParam String from, @RequestParam String to) {
    return insights.appraisal(CurrentUser.userId(), from, to);
  }

  @GetMapping("/config")
  public List<CatoConfigService.ConfigItem> config() {
    return config.list(CurrentUser.userId());
  }

  public record ConfigBody(JsonNode value) {}

  @PutMapping("/config/{key}")
  public CatoConfigService.ConfigItem putConfig(@PathVariable String key, @RequestBody ConfigBody body) {
    return config.put(CurrentUser.userId(), key, body.value());
  }

  @DeleteMapping("/config/{key}")
  public CatoConfigService.ConfigItem resetConfig(@PathVariable String key) {
    return config.reset(CurrentUser.userId(), key);
  }

  /** Builds and keeps a CV version from the record (spec 5.3): name, target, description. */
  @PostMapping("/cv-versions/build")
  public ObjectNode buildCv(@RequestBody(required = false) JsonNode body) {
    records.list(CurrentUser.userId(), CatoTable.CV_VERSION);
    return cv.build(CurrentUser.userId(), body, "user");
  }

  @PutMapping("/cv-versions/{id}/content")
  public ObjectNode saveCv(@PathVariable UUID id, @RequestBody JsonNode content) {
    return cv.saveContent(CurrentUser.userId(), id, content);
  }

  public record CvText(String text) {}

  @GetMapping("/cv-versions/{id}/text")
  public CvText cvText(@PathVariable UUID id) {
    return new CvText(CatoCvService.plainText(records.get(CurrentUser.userId(), CatoTable.CV_VERSION, id).path("content")));
  }

  /** Interview prep for one application (spec 5.5). */
  @GetMapping("/applications/{id}/prep")
  public ObjectNode prep(@PathVariable UUID id) {
    return prep.prepare(CurrentUser.userId(), id);
  }

  /** Keeps a work document: a PDF, PNG, JPEG or .docx up to 10 MB, with its details. */
  @PostMapping(path = "/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ObjectNode upload(@RequestParam("file") MultipartFile file,
                           @RequestParam(value = "details", required = false) String details) throws IOException {
    JsonNode parsed = details == null || details.isBlank() ? null : com.jizza.engine.api.util.Json.read(details);
    ObjectNode d = parsed instanceof ObjectNode o ? o : com.jizza.engine.api.util.Json.obj();
    return documents.upload(CurrentUser.userId(), file.getOriginalFilename(), file.getContentType(), file.getBytes(), d);
  }

  @GetMapping("/documents/{id}/file")
  public ResponseEntity<byte[]> documentFile(@PathVariable UUID id) {
    var f = documents.file(CurrentUser.userId(), id);
    // Downloaded, never opened on the app's own origin, and nothing in it may run.
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(f.filename()).build().toString())
        .header("X-Content-Type-Options", "nosniff")
        .header("Content-Security-Policy", "sandbox; default-src 'none'")
        .contentType(MediaType.parseMediaType(f.contentType())).body(f.bytes());
  }

  /** Reads a LinkedIn export, CV file or JSON Resume into rows to review; nothing is saved yet. */
  @PostMapping(path = "/imports", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ObjectNode startImport(@RequestParam("file") MultipartFile file, @RequestParam("kind") String kind,
                                @RequestParam(value = "connections", defaultValue = "false") boolean connections) throws IOException {
    return imports.upload(CurrentUser.userId(), kind, file.getOriginalFilename(), file.getContentType(), file.getBytes(), connections);
  }

  @GetMapping("/imports")
  public List<ObjectNode> importsList() {
    return imports.list(CurrentUser.userId());
  }

  @GetMapping("/imports/{id}")
  public ObjectNode importGet(@PathVariable UUID id) {
    return imports.get(CurrentUser.userId(), id);
  }

  @PatchMapping("/imports/{id}/rows/{key}")
  public ObjectNode importRow(@PathVariable UUID id, @PathVariable String key, @RequestBody JsonNode body) {
    return imports.updateRow(CurrentUser.userId(), id, key, body);
  }

  @PostMapping("/imports/{id}/save")
  public ObjectNode importSave(@PathVariable UUID id) {
    return imports.save(CurrentUser.userId(), id);
  }

  @DeleteMapping("/imports/{id}")
  public ObjectNode importDiscard(@PathVariable UUID id) {
    return imports.discard(CurrentUser.userId(), id);
  }

  /** The record as a JSON Resume file. */
  @GetMapping("/export/json-resume")
  public ResponseEntity<ObjectNode> exportJsonResume() {
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("resume.json").build().toString())
        .contentType(MediaType.APPLICATION_JSON).body(imports.jsonResume(CurrentUser.userId()));
  }

  /** Every Work list as stored. */
  @GetMapping("/export/full")
  public ResponseEntity<ObjectNode> exportFull() {
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("work-record.json").build().toString())
        .contentType(MediaType.APPLICATION_JSON).body(imports.fullExport(CurrentUser.userId()));
  }

  /** Reads today and the next week from the user's calendar connectors (times, titles, attendees). */
  @PostMapping("/meetings/sync")
  public com.jizza.platform.usecase.cato.people.CatoMeetingService.SyncResult syncMeetings() {
    return meetings.sync(CurrentUser.userId(), java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")));
  }

  @GetMapping("/meetings/{id}/prep")
  public ObjectNode meetingPrep(@PathVariable UUID id) {
    return meetings.prep(CurrentUser.userId(), id);
  }

  @PostMapping("/meetings/{id}/action-items")
  public ObjectNode addActionItem(@PathVariable UUID id, @RequestBody JsonNode body) {
    return meetings.addActionItem(CurrentUser.userId(), id, body);
  }

  @PatchMapping("/meetings/{id}/action-items/{itemId}")
  public ObjectNode updateActionItem(@PathVariable UUID id, @PathVariable String itemId, @RequestBody JsonNode body) {
    return meetings.updateActionItem(CurrentUser.userId(), id, itemId, body);
  }

  @DeleteMapping("/meetings/{id}/action-items/{itemId}")
  public ObjectNode removeActionItem(@PathVariable UUID id, @PathVariable String itemId) {
    return meetings.removeActionItem(CurrentUser.userId(), id, itemId);
  }

  /** Makes an action item a Jizza task: Cato reminds the user on its due date. */
  @PostMapping("/meetings/{id}/action-items/{itemId}/task")
  public ObjectNode actionItemTask(@PathVariable UUID id, @PathVariable String itemId) {
    return meetings.makeTask(CurrentUser.userId(), id, itemId);
  }

  @GetMapping("/{kind}")
  public List<ObjectNode> list(@PathVariable String kind) {
    return records.list(CurrentUser.userId(), table(kind));
  }

  @GetMapping("/{kind}/{id}")
  public ObjectNode get(@PathVariable String kind, @PathVariable UUID id) {
    return records.get(CurrentUser.userId(), table(kind), id);
  }

  @PostMapping("/{kind}")
  public ObjectNode create(@PathVariable String kind, @RequestBody JsonNode body) {
    return records.create(CurrentUser.userId(), table(kind), body, "manual", null);
  }

  @PatchMapping("/{kind}/{id}")
  public ObjectNode update(@PathVariable String kind, @PathVariable UUID id, @RequestBody JsonNode body) {
    return records.update(CurrentUser.userId(), table(kind), id, body, "manual");
  }

  @DeleteMapping("/{kind}/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(@PathVariable String kind, @PathVariable UUID id) {
    if (table(kind) == CatoTable.DOCUMENT) {
      documents.delete(CurrentUser.userId(), id);
      return;
    }
    records.delete(CurrentUser.userId(), table(kind), id, "manual");
  }

  private static CatoTable table(String kind) {
    return CatoTable.byPath(kind).filter(t -> !t.single)
        .orElseThrow(() -> new NotFoundException("Work list", kind));
  }
}
