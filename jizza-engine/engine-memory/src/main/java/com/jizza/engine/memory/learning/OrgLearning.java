package com.jizza.engine.memory.learning;

import com.jizza.engine.api.memory.OrgContentScope;
import com.jizza.engine.api.memory.OrgMemoryRules;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * What may be learned from a run that handled the content of a shared organization account. Nothing
 * is, unless the organization allows its members' agents to remember; what is then learned is
 * tagged {@code org:<account id>} so it shows as "From &lt;account&gt;" and goes when the person leaves.
 */
@Component
public class OrgLearning {

  public static final String PREFIX = OrgContentScope.SOURCE_PREFIX;

  private final ObjectProvider<OrgMemoryRules> rules;

  public OrgLearning(ObjectProvider<OrgMemoryRules> rules) {
    this.rules = rules;
  }

  /** Whether the run on this thread may be learned from; false when it holds organization content. */
  public boolean mayLearn(UUID userId) {
    Optional<OrgContentScope.Frame> frame = OrgContentScope.current();
    if (frame.isEmpty()) return true;
    OrgMemoryRules r = rules.getIfAvailable();
    return r != null && r.mayRemember(userId, frame.get().workspaceId());
  }

  /** The source reference of a fact learned on this thread: the tag, then the usual reference. */
  public static String tag(String sourceRef) {
    return OrgContentScope.current().map(f -> PREFIX + f.workspaceId() + ";" + sourceRef).orElse(sourceRef);
  }

  /** The account a tagged source reference came from, if it did. */
  public static Optional<UUID> accountOf(String sourceRef) {
    return OrgContentScope.accountOf(sourceRef);
  }
}
