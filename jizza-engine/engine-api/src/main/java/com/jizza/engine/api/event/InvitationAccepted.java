package com.jizza.engine.api.event;

import java.util.UUID;

/**
 * A person accepted a request to join a shared account and is now a member. Published inside the
 * accepting transaction, so whatever listens (an organization seating the person) commits or fails
 * with it.
 */
public record InvitationAccepted(UUID workspaceId, UUID userId, UUID invitationId, String email) {}
