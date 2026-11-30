package com.jizza.engine.api.memory;

import java.util.UUID;

/** What an organization lets its members' agents and workflows keep in the member's own memory. */
public interface OrgMemoryRules {

  /** Whether what a member's agent learns from this organization's content may be remembered. */
  boolean mayRemember(UUID userId, UUID workspaceId);

  /** The name of the organization, for "From &lt;account&gt;". */
  String accountName(UUID workspaceId);
}
