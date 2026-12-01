package com.jizza.platform.usecase.organization;

/** How much of a job a person sees (spec 2.5): everything, its progress, or a title and brief. */
public enum ViewLevel {
  NONE, BRIEF, PROGRESS, FULL;

  public boolean atLeast(ViewLevel other) {
    return compareTo(other) >= 0;
  }

  /** Brief-only jobs do not appear on the panel or in lists: they show as a link on another job. */
  public boolean listed() {
    return atLeast(PROGRESS);
  }
}
