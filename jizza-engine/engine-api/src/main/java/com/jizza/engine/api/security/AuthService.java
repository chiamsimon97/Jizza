package com.jizza.engine.api.security;

import com.jizza.engine.api.dto.LoginResult;
import com.jizza.engine.api.dto.MfaSetup;
import com.jizza.engine.api.dto.SecurityStatus;
import com.jizza.engine.api.dto.SessionDto;
import java.net.InetAddress;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Registration, login, MFA, step-up, session lifecycle, recovery and lockout (R3 to R6). */
public interface AuthService {

  default UUID register(String email, String password) {
    return register(RegistrationRequest.individual(email, password));
  }

  /**
   * Creates the account, its personal workspace and, for an organization sign-up, the organization.
   * Returns null, without an error, when the address already has an account: the owner is emailed
   * instead, so the sign-up form cannot reveal who has one.
   */
  UUID register(RegistrationRequest request);

  LoginResult login(String email, String password, String device, InetAddress ip, String clientKey);

  LoginResult verifyMfa(String mfaToken, String code, String device, InetAddress ip, String clientKey);

  /**
   * Starts enrolling an authenticator. Replacing one that already protects the account needs a
   * code from it (or a recovery code) as {@code currentCode}; the first one needs none.
   */
  MfaSetup setupMfa(UUID userId, String currentCode);

  /**
   * Prove a code from the staged authenticator and switch two-step sign-in on. The session that did
   * it counts as having passed the second factor; every other session is signed out.
   *
   * @return fresh one-time recovery codes, shown once
   */
  List<String> confirmMfa(UUID userId, UUID sessionId, String code);

  /** Replace every recovery code with a new set. Old ones stop working at once. */
  List<String> regenerateRecoveryCodes(UUID userId, String code);

  /** Turn two-step sign-in off. Refused when the deployment requires it. */
  void disableMfa(UUID userId, String code);

  SecurityStatus status(UUID userId, UUID sessionId);

  default void stepUp(UUID userId, UUID sessionId, String password) {
    stepUp(userId, sessionId, password, null);
  }

  /**
   * @param window how long the confirmation unlocks sensitive actions; null for the configured
   *     freshness
   */
  void stepUp(UUID userId, UUID sessionId, String password, java.time.Duration window);

  /**
   * Checks the password for one action only, such as placing a broker order: the same attempt
   * limit and failure counting as a step-up, but nothing else is unlocked afterwards.
   */
  void confirmPassword(UUID userId, UUID sessionId, String password);

  void logout(UUID userId, UUID sessionId);

  void logoutEverywhere(UUID userId);

  void revokeSession(UUID userId, UUID sessionId);

  List<SessionDto> sessions(UUID userId, UUID currentSessionId);

  /**
   * Issue a reset token for the account at {@code email}, or empty for an unknown address. The mail
   * must go to {@link ResetIssued#sendTo()}, the address on record, never the address the requester
   * typed: a look-alike that only matches case-insensitively must not receive the token.
   */
  Optional<ResetIssued> requestPasswordReset(String email, String clientKey);

  /** A reset token and the stored address it must be mailed to. */
  record ResetIssued(String token, String sendTo) {}

  void resetPassword(String token, String newPassword);

  /** Change the password and sign out every other session, keeping {@code sessionId}. */
  void changePassword(UUID userId, UUID sessionId, String currentPassword, String newPassword);
}
