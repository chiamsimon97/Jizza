package com.jizza.engine.api.memory;

import com.jizza.engine.api.enums.DataClassification;
import java.util.List;

/**
 * Which memories a reader may see. A memory is visible when it is shared (no domains) or shares a
 * domain with the reader; {@code allDomains} sees every domain. Restricted facts are seen only with
 * {@code withRestricted}, which only the user looking at their own memory has: no agent is ever
 * handed one, whatever its domains. {@code hideSensitive} also hides health and financial facts: it
 * is set while an agent works with the content of an organization.
 */
public record MemoryScope(List<String> domains, boolean allDomains, boolean withRestricted,
                          boolean hideSensitive) {

  public MemoryScope(List<String> domains, boolean allDomains, boolean withRestricted) {
    this(domains, allDomains, withRestricted, false);
  }

  /** The same scope, without health and financial facts. */
  public MemoryScope withoutSensitive() {
    return new MemoryScope(domains, allDomains, withRestricted, true);
  }

  /** The user, looking at their own memory. */
  public static MemoryScope everything() { return new MemoryScope(List.of(), true, true); }

  /** An agent allowed every domain (the orchestrator, when configured so); still no restricted facts. */
  public static MemoryScope everyDomain() { return new MemoryScope(List.of(), true, false); }

  public static MemoryScope sharedOnly() { return new MemoryScope(List.of(), false, false); }

  public static MemoryScope of(List<String> domains) {
    return new MemoryScope(List.copyOf(domains), false, false);
  }

  /** Whether a memory with these domains is in scope, restriction aside. */
  public boolean sees(List<String> memoryDomains) {
    if (allDomains || memoryDomains == null || memoryDomains.isEmpty()) return true;
    return memoryDomains.stream().anyMatch(domains::contains);
  }

  public boolean sees(List<String> memoryDomains, boolean restricted) {
    return (withRestricted || !restricted) && sees(memoryDomains);
  }

  public boolean sees(List<String> memoryDomains, boolean restricted, DataClassification classification) {
    if (hideSensitive && (classification == DataClassification.HEALTH
        || classification == DataClassification.FINANCIAL)) return false;
    return sees(memoryDomains, restricted);
  }
}
