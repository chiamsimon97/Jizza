package com.jizza.platform.api.rest.modules;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.security.session.CurrentUser;
import com.jizza.engine.security.session.SessionService;
import com.jizza.platform.usecase.modules.ModuleDataUseCase;
import com.jizza.platform.usecase.modules.ModuleUseCase;
import com.jizza.platform.usecase.modules.PageGenerator;
import com.jizza.platform.usecase.modules.RecordRows;
import java.util.List;
import java.util.Map;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Module Builder (M4): modules and pages under an agent, their data and buttons, record types
 * and the rows Jizza keeps. Exists only while {@code jizza.modules.enabled} is on.
 */
@RestController
@AuthenticatedOnly
@ConditionalOnProperty(name = "jizza.modules.enabled", havingValue = "true")
public class ModuleController {

  private final ModuleUseCase modules;
  private final ModuleDataUseCase data;
  private final RecordRows records;
  private final SessionService sessions;
  private final PageGenerator generator;

  public ModuleController(ModuleUseCase modules, ModuleDataUseCase data, RecordRows records, SessionService sessions,
                          PageGenerator generator) {
    this.generator = generator;
    this.modules = modules;
    this.data = data;
    this.records = records;
    this.sessions = sessions;
  }

  private static UUID me() {
    return CurrentUser.userId();
  }

  @GetMapping("/api/modules/status")
  public Map<String, Object> status() {
    return Map.of("enabled", true);
  }

  // ── Modules and pages ───────────────────────────────────────────────────────

  @GetMapping("/api/modules")
  public ModuleUseCase.Modules list(@RequestParam(required = false) UUID agentId) {
    return modules.list(me(), agentId);
  }

  @PostMapping("/api/modules")
  @ResponseStatus(HttpStatus.CREATED)
  public ModuleUseCase.ModuleView create(@RequestBody ModuleUseCase.CreateModule body) {
    return modules.create(me(), body, "user");
  }

  @GetMapping("/api/modules/{id}")
  public ModuleUseCase.ModuleView get(@PathVariable UUID id) {
    return modules.get(me(), id);
  }

  @PatchMapping("/api/modules/{id}")
  public ModuleUseCase.ModuleView update(@PathVariable UUID id, @RequestBody ModuleUseCase.UpdateModule body) {
    return modules.update(me(), id, body);
  }

  @DeleteMapping("/api/modules/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(@PathVariable UUID id) {
    modules.delete(me(), id);
  }

  @PostMapping("/api/modules/{id}/pages")
  @ResponseStatus(HttpStatus.CREATED)
  public ModuleUseCase.PageView addPage(@PathVariable UUID id, @RequestBody ModuleUseCase.SavePage body) {
    return modules.addPage(me(), id, body);
  }

  @GetMapping("/api/modules/{id}/pages/{slug}")
  public ModuleUseCase.PageView page(@PathVariable UUID id, @PathVariable String slug) {
    return modules.page(me(), id, slug);
  }

  @PatchMapping("/api/modules/{id}/pages/{slug}")
  public ModuleUseCase.PageView savePage(@PathVariable UUID id, @PathVariable String slug,
                                         @RequestBody ModuleUseCase.SavePage body) {
    return modules.savePage(me(), id, slug, body);
  }

  @DeleteMapping("/api/modules/{id}/pages/{slug}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void deletePage(@PathVariable UUID id, @PathVariable String slug) {
    modules.deletePage(me(), id, slug);
  }

  @PostMapping("/api/modules/{id}/pages/{slug}/publish")
  public ModuleUseCase.PageView publish(@PathVariable UUID id, @PathVariable String slug) {
    return modules.publish(me(), id, slug);
  }

  @GetMapping("/api/modules/{id}/pages/{slug}/versions")
  public List<ModuleUseCase.VersionView> versions(@PathVariable UUID id, @PathVariable String slug) {
    return modules.versions(me(), id, slug);
  }

  @PostMapping("/api/modules/{id}/pages/{slug}/versions/{version}/restore")
  public ModuleUseCase.PageView restore(@PathVariable UUID id, @PathVariable String slug, @PathVariable int version) {
    return modules.restore(me(), id, slug, version);
  }

  @PostMapping("/api/modules/{id}/pages/{slug}/data")
  public ModuleDataUseCase.Data data(@PathVariable UUID id, @PathVariable String slug,
                                     @RequestBody ModuleDataUseCase.DataRequest body) {
    return data.data(me(), id, slug, body);
  }

  @PostMapping("/api/modules/{id}/pages/{slug}/actions")
  public ModuleDataUseCase.ActionResult act(@PathVariable UUID id, @PathVariable String slug,
                                            @RequestBody ModuleDataUseCase.ActionRequest body) {
    return data.act(me(), id, slug, body, () -> sessions.stepUpFresh(CurrentUser.sessionId()));
  }

  // ── Organizations ───────────────────────────────────────────────────────────

  @PostMapping("/api/modules/{id}/org")
  public ModuleUseCase.ModuleView requestOrg(@PathVariable UUID id, @RequestBody ModuleUseCase.OrgRequest body) {
    return modules.requestOrg(me(), id, body);
  }

  @DeleteMapping("/api/modules/{id}/org")
  public ModuleUseCase.ModuleView leaveOrg(@PathVariable UUID id) {
    return modules.leaveOrg(me(), id);
  }

  @GetMapping("/api/modules/org-reviews")
  public List<ModuleUseCase.OrgReview> reviews() {
    return modules.reviews(me());
  }

  @PostMapping("/api/modules/org-reviews/{id}")
  public ModuleUseCase.ModuleView review(@PathVariable UUID id, @RequestBody ModuleUseCase.OrgDecision body) {
    return modules.review(me(), id, body);
  }

  // ── Sources ─────────────────────────────────────────────────────────────────

  @GetMapping("/api/modules/sources")
  public ModuleDataUseCase.Sources sources() {
    return data.sources(me());
  }

  @GetMapping("/api/modules/tool-uses")
  public List<ModuleUseCase.ToolUse> toolUses() {
    return modules.toolUses(me());
  }

  /** Describe a page: Jizza builds (or changes) a draft from the person's words and chosen tools. */
  @PostMapping("/api/modules/generate")
  public PageGenerator.Result generate(@RequestBody PageGenerator.Request body) {
    return generator.generate(me(), body);
  }

  @PostMapping("/api/modules/sources/preview")
  public ModuleDataUseCase.Preview preview(@RequestBody JsonNode source) {
    // Either the source itself or {"source": {...}}.
    return data.preview(me(), source != null && source.path("source").isObject() ? source.path("source") : source);
  }

  // ── Record types and rows ───────────────────────────────────────────────────

  @GetMapping("/api/record-types")
  public List<RecordRows.TypeView> types() {
    return records.types(me());
  }

  @PostMapping("/api/record-types")
  @ResponseStatus(HttpStatus.CREATED)
  public RecordRows.TypeView createType(@RequestBody RecordRows.SaveType body) {
    return records.save(me(), null, body);
  }

  @GetMapping("/api/record-types/{id}")
  public RecordRows.TypeView type(@PathVariable UUID id) {
    return records.type(me(), id);
  }

  @PutMapping("/api/record-types/{id}")
  public RecordRows.TypeView saveType(@PathVariable UUID id, @RequestBody RecordRows.SaveType body) {
    return records.save(me(), id, body);
  }

  @DeleteMapping("/api/record-types/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void deleteType(@PathVariable UUID id) {
    records.delete(me(), id);
  }

  @GetMapping("/api/record-types/{id}/rows")
  public JsonNode rows(@PathVariable UUID id) {
    return records.listAsJson(me(), id);
  }

  @PostMapping("/api/record-types/{id}/rows")
  @ResponseStatus(HttpStatus.CREATED)
  public JsonNode addRow(@PathVariable UUID id, @RequestBody JsonNode row) {
    return records.add(me(), id, row);
  }

  @PatchMapping("/api/record-types/{id}/rows/{rowId}")
  public JsonNode updateRow(@PathVariable UUID id, @PathVariable UUID rowId, @RequestBody JsonNode row) {
    return records.update(me(), id, rowId, row);
  }

  @DeleteMapping("/api/record-types/{id}/rows/{rowId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void deleteRow(@PathVariable UUID id, @PathVariable UUID rowId) {
    records.deleteRow(me(), id, rowId);
  }
}
