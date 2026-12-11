package com.jizza.engine.api.activity;

/**
 * Where a running job's activity goes: the Activity panel's timeline, live over the user's socket
 * and kept for reopening later. One sink per job.
 */
public interface ActivitySink {

  void emit(ActivityEvent event);

  /** Set when the user pressed Stop; the agent loop checks it between steps. */
  boolean cancelled();

  /**
   * What started the job: {@code chat} when the user typed a message, otherwise {@code
   * continuation}, {@code signal}, ... Tools that may only act on the user's own words (saving a
   * standing instruction) check it.
   */
  default String origin() { return null; }

  /** The conversation the job belongs to, if any. */
  default java.util.UUID conversationId() { return null; }

  /**
   * The organization account whose content this job has handled, once a tool has handed it some
   * (an {@code org.content} event). From then on the rest of the job is held to the organization's
   * rules for what may be remembered.
   */
  default java.util.Optional<java.util.UUID> orgContent() { return java.util.Optional.empty(); }

  /**
   * True once something this job read from outside tried to give orders (an {@code
   * outside.orders} event). From then on every action that changes something asks first.
   */
  default boolean outsideOrders() { return false; }
}
