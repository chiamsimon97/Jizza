package com.jizza.engine.api.connector;

import com.jizza.engine.api.dto.ConnectionDto;
import java.net.URI;
import java.util.UUID;

/** The hardened authorization-code handshake (R24). */
public interface OAuthService {

  /** Build the provider authorize URL, minting a single-use expiring state bound to the session. */
  URI startAuth(UUID connectionId, UUID sessionId);

  /**
   * Exchange the code. Rejects unknown, expired or replayed state, and state that comes back to a
   * browser other than the one that started the handshake.
   *
   * @param browserState the state the starting browser was given in its own cookie; null when the
   *     browser finishing the handshake has none
   */
  ConnectionDto completeCallback(String state, String code, String browserState);

  /** Refresh (with rotation) when the access token is near expiry; transparent to callers. */
  ConnectionDto refreshIfNeeded(UUID connectionId);

  /** Revoke at the provider where configured, then clear stored tokens. */
  void revoke(UUID connectionId);

  TestResult test(UUID connectionId);

  record TestResult(boolean ok, int httpStatus, String message) {}
}
