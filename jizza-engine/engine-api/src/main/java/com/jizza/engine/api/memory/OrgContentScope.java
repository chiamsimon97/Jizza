package com.jizza.engine.api.memory;

import java.util.Optional;
import java.util.UUID;

/**
 * Marks the code running on this thread as working with the content of a shared organization
 * account (a job, a unit note). While it is open, memory search leaves out restricted, health and
 * financial facts, and nothing is learned from the run unless the organization allows it.
 */
public final class OrgContentScope {

  public record Frame(UUID workspaceId) {}

  private static final ThreadLocal<Frame> CURRENT = new ThreadLocal<>();

  /** What a fact learned from an organization's content has in front of its source reference. */
  public static final String SOURCE_PREFIX = "org:";

  private OrgContentScope() {}

  /** The account a source reference was tagged with, if it was. */
  public static Optional<UUID> accountOf(String sourceRef) {
    if (sourceRef == null || !sourceRef.startsWith(SOURCE_PREFIX)) return Optional.empty();
    int end = sourceRef.indexOf(';');
    try {
      return Optional.of(UUID.fromString(sourceRef.substring(SOURCE_PREFIX.length(),
          end < 0 ? sourceRef.length() : end)));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  /** The scope opened on this thread, or the one the current job has entered by reading organization content. */
  public static Optional<Frame> current() {
    Frame frame = CURRENT.get();
    if (frame != null) return Optional.of(frame);
    return com.jizza.engine.api.activity.Activity.current()
        .flatMap(com.jizza.engine.api.activity.ActivitySink::orgContent).map(Frame::new);
  }

  public static boolean active() { return current().isPresent(); }

  /** Opens the scope until the returned handle is closed; scopes nest and restore the outer one. */
  public static Handle open(UUID workspaceId) {
    Frame previous = CURRENT.get();
    CURRENT.set(new Frame(workspaceId));
    return () -> {
      if (previous == null) CURRENT.remove(); else CURRENT.set(previous);
    };
  }

  public interface Handle extends AutoCloseable {
    @Override void close();
  }
}
