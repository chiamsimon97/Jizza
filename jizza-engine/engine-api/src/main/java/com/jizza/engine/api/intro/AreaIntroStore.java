package com.jizza.engine.api.intro;

import java.util.Map;
import java.util.UUID;

/**
 * Whether a person finished or skipped the first-run intro of an agent area (Vita's Health, Kai's
 * Portfolio, Cato's Work), so the slides show once and can be opened again by hand.
 */
public interface AreaIntroStore {

  /** Each area the person has a mark for, with "done" or "skipped". */
  Map<String, String> marks(UUID userId);

  /** Records "done" or "skipped" for one area, replacing an earlier mark. */
  void mark(UUID userId, String area, String status);

  /** Forgets the mark, so the intro shows again on an empty area. */
  void clear(UUID userId, String area);
}
