package com.jizza.platform.usecase.organization;

import com.jizza.engine.api.enums.WorkspaceType;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.memory.Actor;
import com.jizza.engine.api.memory.Memory;
import com.jizza.engine.api.memory.MemoryFilter;
import com.jizza.engine.api.memory.MemoryStore;
import com.jizza.engine.api.memory.OrgContentScope;
import com.jizza.engine.api.memory.OrgMemoryRules;
import com.jizza.engine.api.organization.OrgRecords;
import com.jizza.engine.api.organization.OrgStore;
import com.jizza.engine.api.workspace.Membership;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Whose memory is whose (spec 2.12). A shared account has no memory of its own; what a person's
 * agents learn while working its jobs is kept in that person's Individual account, tagged with the
 * account it came from, and only if the account's Admins allow agents to remember job details.
 *
 * <p>Nothing here returns the content of a memory: only how many came from each account, and the two
 * switches. The person sees their own memories on the Memory page; nobody else sees them at all.
 */
@Service
public class OrgMemoryUseCase implements OrgMemoryRules {

  private static final Logger log = LoggerFactory.getLogger(OrgMemoryUseCase.class);
  private static final int ALL = 100_000;

  /** One shared account the person belongs to, as it bears on their memory. */
  public record AccountMemory(UUID workspaceId, String account, String initial, String plan,
                              boolean blueprintsOn, boolean agentsMayRead, boolean agentsMayRemember,
                              int memories) {}

  public record OrgMemory(List<AccountMemory> accounts) {}

  public record Forgotten(UUID workspaceId, int forgotten) {}

  private final WorkspaceDirectory directory;
  private final OrgStore org;
  private final ObjectProvider<MemoryStore> memory;

  public OrgMemoryUseCase(WorkspaceDirectory directory, OrgStore org, ObjectProvider<MemoryStore> memory) {
    this.directory = directory;
    this.org = org;
    this.memory = memory;
  }

  @Override
  public boolean mayRemember(UUID userId, UUID workspaceId) {
    return directory.membership(workspaceId, userId).filter(Membership::active).isPresent()
        && org.settings(workspaceId).map(OrgRecords.Settings::agentsMayRemember).orElse(false);
  }

  @Override
  public String accountName(UUID workspaceId) {
    return directory.workspace(workspaceId).map(w -> w.name()).orElse("an organization");
  }

  @Transactional(readOnly = true)
  public OrgMemory mine(UUID userId) {
    Optional<MemoryStore> store = Optional.ofNullable(memory.getIfAvailable());
    List<Memory> all = store.map(s -> s.list(userId, MemoryFilter.all(ALL))).orElse(List.of());
    List<AccountMemory> out = new ArrayList<>();
    for (Membership m : directory.membershipsOf(userId)) {
      if (!m.active() || !m.workspaceType().hasMembers()) continue;
      Optional<OrgRecords.Settings> settings = org.settings(m.workspaceId());
      int count = (int) all.stream()
          .filter(x -> OrgContentScope.accountOf(x.sourceRef()).filter(m.workspaceId()::equals).isPresent())
          .count();
      String name = m.workspaceName();
      out.add(new AccountMemory(m.workspaceId(), name, name == null || name.isEmpty() ? "?"
          : name.substring(0, 1).toUpperCase(), m.workspaceType() == WorkspaceType.FAMILY ? "family" : "organization",
          settings.isPresent(), settings.map(OrgRecords.Settings::agentsMayRead).orElse(false),
          settings.map(OrgRecords.Settings::agentsMayRemember).orElse(false), count));
    }
    return new OrgMemory(out);
  }

  /** "Forget these": the person's own call, for an account they belong to or once belonged to. */
  @Transactional
  public Forgotten forget(UUID userId, UUID workspaceId) {
    if (directory.membership(workspaceId, userId).isEmpty()) throw new NotFoundException("Account", workspaceId);
    return new Forgotten(workspaceId, forgetFrom(userId, workspaceId));
  }

  /** Forgets every memory learned from the account's content; used when the membership ends. */
  @Transactional
  public int forgetFrom(UUID userId, UUID workspaceId) {
    MemoryStore store = memory.getIfAvailable();
    if (store == null) return 0;
    int n = 0;
    for (Memory m : store.list(userId, MemoryFilter.all(ALL))) {
      if (OrgContentScope.accountOf(m.sourceRef()).filter(workspaceId::equals).isEmpty()) continue;
      try {
        store.forget(userId, m.id(), Actor.system());
        n++;
      } catch (RuntimeException e) {
        log.warn("Could not forget memory {} learned from account {}", m.id(), workspaceId, e);
      }
    }
    return n;
  }
}
