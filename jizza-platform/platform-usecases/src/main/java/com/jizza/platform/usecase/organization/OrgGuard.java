package com.jizza.platform.usecase.organization;

import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.enums.WorkspaceRole;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.workspace.Membership;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The one door into an organization's data: an active membership of the account named in the call,
 * and Blueprints turned on for it. Anything else reads as not found, the platform's Super Admin
 * included: their override in the permission evaluator does not reach {@code org_} data (spec 2.5).
 */
@Service
public class OrgGuard {

  /** Who is acting, in which account, with which role, and the name their work is recorded under. */
  public record Ctx(Access access, Membership member, String actorName) {
    public UUID workspaceId() { return access.workspaceId(); }

    public UUID userId() { return access.userId(); }

    public WorkspaceRole role() { return member.role(); }
  }

  /** Who is really acting for the person: their workflow or their agent, named in what they do. */
  private static final ThreadLocal<String> VIA = new ThreadLocal<>();

  /** Until the handle is closed, what the person does is recorded as done by their workflow or agent. */
  public static Via via(String label) {
    String previous = VIA.get();
    VIA.set(label);
    return () -> {
      if (previous == null) VIA.remove(); else VIA.set(previous);
    };
  }

  /** Closing it puts the person back to acting as themselves. */
  public interface Via extends AutoCloseable {
    @Override void close();
  }

  private final WorkspaceDirectory directory;
  private final OrgStore store;
  private final AuditLog audit;

  public OrgGuard(WorkspaceDirectory directory, OrgStore store, AuditLog audit) {
    this.directory = directory;
    this.store = store;
    this.audit = audit;
  }

  /** An active member of a shared account; Blueprints need not be turned on yet. */
  public Ctx member(Access access) {
    Membership m = directory.membership(access.workspaceId(), access.userId())
        .filter(Membership::active)
        .filter(x -> x.workspaceType().hasMembers())
        .orElseThrow(() -> new NotFoundException("Account", access.workspaceId()));
    String name = store.profile(access.workspaceId(), access.userId())
        .map(p -> p.displayName()).orElse(m.email());
    String via = VIA.get();
    return new Ctx(access, m, via == null ? name : name + "'s " + via);
  }

  /** An active member of an account that has turned Blueprints on. */
  public Ctx enabled(Access access) {
    Ctx ctx = member(access);
    if (store.settings(access.workspaceId()).isEmpty()) {
      throw new NotFoundException("Account", access.workspaceId());
    }
    return ctx;
  }

  /** Writes the change to the organization's log and to the actor's own audit chain. */
  public void changed(Ctx ctx, String kind, String target, Object before, Object after) {
    store.log(ctx.workspaceId(), ctx.userId(), ctx.actorName(), kind, target,
        before == null ? null : Json.toNode(before), after == null ? null : Json.toNode(after));
    audit.record(ctx.userId(), ActorType.USER, ctx.userId(), "org." + kind, target,
        Json.obj().put("workspaceId", ctx.workspaceId().toString()));
  }
}
