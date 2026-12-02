package com.jizza.engine.api.error;

import org.springframework.http.HttpStatus;

/**
 * A person owns at most one Organization and at most one Family. They may still be a member of
 * other people's organizations. Refused with 409 and problem type {@code organization-exists} or
 * {@code family-exists}.
 */
public class OwnershipLimitException extends JizzaException {

  private OwnershipLimitException(String type, String title, String detail) {
    super(HttpStatus.CONFLICT, type, title, detail);
  }

  /** The caller already owns an Organization. */
  public static OwnershipLimitException organizationExists() {
    return new OwnershipLimitException("organization-exists", "You already own an organization",
        "You can own one organization. You can still join other organizations when they invite you.");
  }

  /** The caller already has a Family. */
  public static OwnershipLimitException familyExists() {
    return new OwnershipLimitException("family-exists", "You already have a Family",
        "You already have a Family. Invite people to it from Members.");
  }

  /** The person ownership would go to already owns one of that kind. */
  public static OwnershipLimitException recipientOwnsOne(boolean family) {
    return family
        ? new OwnershipLimitException("family-exists", "They already own a Family",
            "That person already owns a Family, so they can't take this one over.")
        : new OwnershipLimitException("organization-exists", "They already own an organization",
            "That person already owns an organization, so they can't take this one over.");
  }
}
