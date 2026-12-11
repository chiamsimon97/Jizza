package com.jizza.engine.api.security;

import java.util.UUID;

/**
 * Whether a person has proved they receive mail at their account's address (JZ-14). Anything that
 * grants access because of an email address (an invitation, the super admin role) asks this first.
 */
public interface EmailVerification {

  boolean verified(UUID userId);

  /** Confirms the address the emailed link was sent to. */
  void verify(String token);

  /** Emails a fresh link; an already verified account gets none. */
  void resend(UUID userId);
}
