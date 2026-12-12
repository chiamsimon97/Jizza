package com.jizza.platform.usecase.recipe;

import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.authz.PermissionEvaluator;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.error.ConflictException;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.PermissionDeniedException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.knowledge.RecipeTemplates;
import com.jizza.engine.api.knowledge.RecipeTemplates.Template;
import com.jizza.engine.api.knowledge.Recipes;
import com.jizza.engine.api.knowledge.Recipes.Recipe;
import com.jizza.engine.api.orchestrator.AgentDirectory;
import com.jizza.engine.api.security.HiddenOrders;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workspace.Membership;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Recipes an organization shares, the way it shares agent templates: an Owner or Admin writes and
 * publishes one; a member adds it as a personal copy under one of their agents; when the
 * organization changes it, the member sees that a newer version exists and takes it only if they
 * want. A locked copy takes none. Text that reads like orders hidden for the AI is refused.
 */
@Service
public class RecipeTemplateUseCase {

  /** A template as admins and members see it. {@code addedTo}: the member's agents that have a copy. */
  public record View(UUID id, UUID workspaceId, String workspaceName, String name, String whenToUse,
                     String steps, String answerFormat, List<String> apps, int version,
                     boolean published, List<UUID> addedTo) {}

  public record Body(String name, String whenToUse, String steps, String answerFormat,
                     List<String> apps) {}

  private static final int MAX_TEXT = 4_000;

  private final RecipeTemplates templates;
  private final Recipes recipes;
  private final AgentDirectory directory;
  private final WorkspaceDirectory workspaces;
  private final PermissionEvaluator permissions;
  private final AuditLog audit;

  public RecipeTemplateUseCase(RecipeTemplates templates, Recipes recipes, AgentDirectory directory,
                               WorkspaceDirectory workspaces, PermissionEvaluator permissions,
                               AuditLog audit) {
    this.templates = templates;
    this.recipes = recipes;
    this.directory = directory;
    this.workspaces = workspaces;
    this.permissions = permissions;
    this.audit = audit;
  }

  // ── Owners and Admins, in the active organization ─────────────────────────────

  @Transactional(readOnly = true)
  public List<View> list(UUID workspaceId) {
    return templates.list(workspaceId).stream().map(t -> view(t, List.of())).toList();
  }

  @Transactional
  public View create(UUID userId, UUID workspaceId, Body body) {
    Recipes.Draft d = valid(body, true);
    Template saved = templates.create(workspaceId, userId, d);
    audit.record(userId, ActorType.USER, null, "recipe_template.created", saved.name(),
        Json.obj().put("templateId", saved.id().toString()).put("workspaceId", workspaceId.toString()));
    return view(saved, List.of());
  }

  @Transactional
  public View update(UUID userId, UUID workspaceId, UUID templateId, Body body) {
    inWorkspace(workspaceId, templateId);
    Template saved = templates.update(templateId, valid(body, false));
    audit.record(userId, ActorType.USER, null, "recipe_template.updated", saved.name(),
        Json.obj().put("templateId", templateId.toString()).put("version", saved.version()));
    return view(saved, List.of());
  }

  @Transactional
  public View publish(UUID userId, UUID workspaceId, UUID templateId, boolean published) {
    Template t = inWorkspace(workspaceId, templateId);
    if (published) scan(t.name(), t.whenToUse(), t.steps(), t.answerFormat());
    Template saved = templates.setPublished(templateId, published);
    audit.record(userId, ActorType.USER, null,
        published ? "recipe_template.published" : "recipe_template.unpublished", saved.name(),
        Json.obj().put("templateId", templateId.toString()).put("version", saved.version()));
    return view(saved, List.of());
  }

  @Transactional
  public void delete(UUID userId, UUID workspaceId, UUID templateId) {
    Template t = inWorkspace(workspaceId, templateId);
    if (t.published()) throw new ValidationException("Unpublish the recipe before deleting it");
    templates.delete(templateId);
    audit.record(userId, ActorType.USER, null, "recipe_template.deleted", t.name(), null);
  }

  // ── Members, from any organization they belong to ─────────────────────────────

  /** Published recipes of every organization the user belongs to and may see templates in. */
  @Transactional(readOnly = true)
  public List<View> available(UUID userId) {
    List<UUID> visible = workspaces.membershipsOf(userId).stream()
        .filter(Membership::active).map(Membership::workspaceId)
        .filter(ws -> permissions.isAllowed(userId, ws, Permissions.AGENT_TEMPLATE_VIEW))
        .toList();
    return templates.published(visible).stream()
        .map(t -> view(t, templates.copiedTo(userId, t.id()))).toList();
  }

  /** Adds a personal copy under one of the user's agents (Jizza when none is named). */
  @Transactional
  public Recipe addCopy(UUID userId, UUID templateId, UUID agentId) {
    Template t = templates.find(templateId).filter(Template::published)
        .orElseThrow(() -> new NotFoundException("Recipe template", templateId));
    member(userId, t);
    UUID agent = agentId != null ? agentId : directory.orchestrator(userId).id();
    if (templates.copiedTo(userId, templateId).contains(agent)) {
      throw new ConflictException("That agent already has this recipe");
    }
    Recipe copy = recipes.add(userId, agent, draft(t), Recipes.ORG,
        "Added from " + orgName(t) + " (version " + t.version() + ")", t.id(), t.version());
    audit.record(userId, ActorType.USER, null, "recipe_template.copied", t.name(),
        Json.obj().put("templateId", templateId.toString()).put("recipeId", copy.id().toString()));
    return copy;
  }

  /** Takes the organization's newer version into the user's copy, as a new version of it. */
  @Transactional
  public Recipe takeUpdate(UUID userId, UUID recipeId) {
    Recipe copy = recipes.get(userId, recipeId);
    if (copy.templateId() == null) {
      throw new ValidationException("This recipe didn't come from your organization");
    }
    Template t = templates.find(copy.templateId()).filter(Template::published)
        .orElseThrow(() -> new ValidationException("Your organization no longer shares this recipe"));
    member(userId, t);
    if (copy.templateVersion() != null && t.version() <= copy.templateVersion()) {
      throw new ConflictException("You already have the latest version");
    }
    Recipe updated = recipes.revise(userId, recipeId, copy.version(), draft(t), Recipes.ORG,
        "Update from " + orgName(t) + " (version " + t.version() + ")", t.version());
    audit.record(userId, ActorType.USER, null, "recipe_template.update_taken", t.name(),
        Json.obj().put("templateId", t.id().toString()).put("recipeId", recipeId.toString())
            .put("version", t.version()));
    return updated;
  }

  // ── helpers ───────────────────────────────────────────────────────────────────

  private void member(UUID userId, Template t) {
    if (!permissions.isAllowed(userId, t.workspaceId(), Permissions.AGENT_TEMPLATE_INSTALL)) {
      throw new PermissionDeniedException(Permissions.AGENT_TEMPLATE_INSTALL, "recipe templates");
    }
  }

  private Template inWorkspace(UUID workspaceId, UUID templateId) {
    return templates.find(templateId).filter(t -> t.workspaceId().equals(workspaceId))
        .orElseThrow(() -> new NotFoundException("Recipe template", templateId));
  }

  private static Recipes.Draft draft(Template t) {
    return new Recipes.Draft(t.name(), t.whenToUse(), t.steps(), t.answerFormat(), t.apps(), null);
  }

  private static Recipes.Draft valid(Body b, boolean creating) {
    if (b == null) throw new ValidationException("Nothing to save");
    String name = trim(b.name());
    String when = trim(b.whenToUse());
    String steps = trim(b.steps());
    String format = trim(b.answerFormat());
    if (creating && (name == null || when == null || steps == null)) {
      throw new ValidationException("A recipe needs a name, when to use it and its steps");
    }
    if (name != null && name.length() > 120) throw new ValidationException("Keep the name under 120 characters");
    for (String s : new String[] {when, steps, format}) {
      if (s != null && s.length() > MAX_TEXT) {
        throw new ValidationException("Keep each part under " + MAX_TEXT + " characters");
      }
    }
    scan(name, when, steps, format);
    List<String> apps = null;
    if (b.apps() != null) {
      apps = new ArrayList<>();
      for (String a : b.apps()) if (a != null && !a.isBlank()) apps.add(a.strip());
    }
    return new Recipes.Draft(name, when, steps, format, apps, null);
  }

  /** Every member's agents would follow this text, so orders hidden for the AI are refused. */
  private static void scan(String... parts) {
    for (String p : parts) {
      if (p == null) continue;
      var found = HiddenOrders.find(p);
      if (found.isPresent()) {
        throw new ValidationException("This recipe has text that reads like orders hidden for the AI (\""
            + found.get() + "\"). Take it out and save again.");
      }
    }
  }

  private String orgName(Template t) {
    return workspaces.workspace(t.workspaceId()).map(WorkspaceDirectory.Workspace::name)
        .orElse("your organization");
  }

  private View view(Template t, List<UUID> addedTo) {
    return new View(t.id(), t.workspaceId(), orgName(t), t.name(), t.whenToUse(), t.steps(),
        t.answerFormat(), t.apps(), t.version(), t.published(), addedTo);
  }

  private static String trim(String s) {
    if (s == null) return null;
    String t = s.strip();
    return t.isEmpty() ? null : t;
  }
}
