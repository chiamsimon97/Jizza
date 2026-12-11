package com.jizza.platform.api.rest;

import com.jizza.engine.api.dto.LoginResult;
import com.jizza.engine.api.dto.SecurityStatus;
import com.jizza.engine.api.dto.SessionDto;
import com.jizza.engine.api.enums.WorkspaceType;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.StepUpRequiredException;
import com.jizza.engine.api.security.AuthService;
import com.jizza.engine.api.security.RegistrationRequest;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.api.util.PublicEndpoint;
import com.jizza.engine.security.session.CurrentUser;
import com.jizza.engine.security.session.SessionCookies;
import com.jizza.engine.security.session.SessionService;
import com.jizza.platform.api.rest.dto.Requests;
import com.jizza.platform.api.rest.dto.Responses;
import com.jizza.platform.usecase.workspace.MembershipUseCase;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Registration, sign-in, MFA, step-up, sessions and recovery (R3-R6).
 *
 * <p>The session cookie is set here and nowhere else. Note what the responses deliberately omit:
 * the recovery endpoint answers identically whether or not the address exists, and the reset token
 * is emailed rather than returned.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

  private static final Logger log = LoggerFactory.getLogger(AuthController.class);

  private final AuthService auth;
  private final SessionCookies cookies;
  private final ObjectProvider<com.jizza.engine.api.mail.MailSender> mail;
  private final MembershipUseCase memberships;
  private final SessionService sessions;
  private final com.jizza.engine.api.security.EmailVerification emailVerification;

  public AuthController(AuthService auth, SessionCookies cookies,
                        ObjectProvider<com.jizza.engine.api.mail.MailSender> mail,
                        MembershipUseCase memberships, SessionService sessions,
                        com.jizza.engine.api.security.EmailVerification emailVerification) {
    this.emailVerification = emailVerification;
    this.auth = auth;
    this.cookies = cookies;
    this.mail = mail;
    this.memberships = memberships;
    this.sessions = sessions;
  }

  /**
   * Issues the XSRF-TOKEN cookie to a browser that has none yet. CsrfCookieFilter writes the cookie
   * on any response; this endpoint just gives a fresh page something public to call first.
   */
  @PublicEndpoint
  @GetMapping("/csrf")
  public ResponseEntity<Void> csrf() {
    return ResponseEntity.noContent().build();
  }

  @PublicEndpoint
  @PostMapping("/register")
  public Responses.Message register(@Valid @RequestBody Requests.Register request) {
    auth.register(new RegistrationRequest(request.email(), request.password(),
        request.accountType() == null ? WorkspaceType.PERSONAL : request.accountType(),
        request.organizationName(), request.invitationToken()));
    return new Responses.Message("Account created. Sign in to continue.");
  }

  /**
   * What an emailed sign-up link is for: the invited address and the organization's name. An
   * unknown, used or expired token is simply not found. The token comes in the body, never the
   * path, so it stays out of access logs and proxies (JZ-I2).
   */
  @PublicEndpoint
  @PostMapping("/invitations/lookup")
  public Responses.InvitationPreview invitation(
      @Valid @RequestBody Requests.InvitationLookup request) {
    return memberships.bySignupToken(request.token())
        .map(i -> new Responses.InvitationPreview(i.email(), i.workspaceName()))
        .orElseThrow(() -> new NotFoundException("Invitation", "from this link"));
  }

  @PublicEndpoint
  @PostMapping("/login")
  public ResponseEntity<Responses.LoginResult> login(@Valid @RequestBody Requests.Login request,
                                                     HttpServletRequest http) {
    var result = auth.login(request.email(), request.password(), deviceOf(http), ipOf(http),
        clientKey(http));
    return withSession(result);
  }

  @PublicEndpoint
  @PostMapping("/mfa/verify")
  public ResponseEntity<Responses.LoginResult> verifyMfa(@Valid @RequestBody Requests.MfaVerify request,
                                                         HttpServletRequest http) {
    var result = auth.verifyMfa(request.mfaToken(), request.code(), deviceOf(http), ipOf(http),
        clientKey(http));
    return withSession(result);
  }

  private ResponseEntity<Responses.LoginResult> withSession(LoginResult result) {
    if (result.sessionToken() == null) {
      return ResponseEntity.ok(new Responses.LoginResult(result.mfaRequired(), result.mfaToken(),
          result.userId(), false));
    }
    boolean enroll = auth.status(result.userId(), result.sessionId()).enrollmentRequired();
    return ResponseEntity.ok()
        .header(HttpHeaders.SET_COOKIE, cookies.issue(result.sessionToken()).toString())
        .body(new Responses.LoginResult(false, null, result.userId(), enroll));
  }

  /** The signed-in account's protection: two-step status, whether setup is still owed, codes left. */
  @AuthenticatedOnly
  @GetMapping("/me")
  public SecurityStatus me() {
    var principal = CurrentUser.require();
    return auth.status(principal.userId(), principal.sessionId());
  }

  /**
   * Starts enrolling an authenticator. The first one needs no re-authentication: the user has just
   * signed in with their password, and until it is set up the password is the only factor anyway.
   * Replacing one that already protects the account needs a fresh step-up first, and a code from
   * the current authenticator (or a recovery code).
   */
  @AuthenticatedOnly
  @PostMapping("/mfa/setup")
  public Responses.MfaSetup setupMfa(
      @RequestBody(required = false) Requests.MfaSetupStart request) {
    var principal = CurrentUser.require();
    if (auth.status(principal.userId(), principal.sessionId()).mfaEnabled()
        && !sessions.stepUpFresh(principal.sessionId())) {
      throw new StepUpRequiredException();
    }
    var setup = auth.setupMfa(CurrentUser.userId(),
        request == null ? null : request.currentCode());
    return new Responses.MfaSetup(setup.secret(), setup.provisioningUri());
  }

  @AuthenticatedOnly
  @PostMapping("/mfa/confirm")
  public Responses.RecoveryCodes confirmMfa(@Valid @RequestBody Requests.MfaConfirm request) {
    var principal = CurrentUser.require();
    return new Responses.RecoveryCodes(
        auth.confirmMfa(principal.userId(), principal.sessionId(), request.code()));
  }

  /** New recovery codes replace the old ones. Needs a fresh step-up and a current code. */
  @AuthenticatedOnly
  @PostMapping("/mfa/recovery-codes")
  @com.jizza.engine.api.util.StepUpRequired
  public Responses.RecoveryCodes regenerateRecoveryCodes(
      @Valid @RequestBody Requests.MfaCode request) {
    return new Responses.RecoveryCodes(
        auth.regenerateRecoveryCodes(CurrentUser.userId(), request.code()));
  }

  @AuthenticatedOnly
  @PostMapping("/mfa/disable")
  @com.jizza.engine.api.util.StepUpRequired
  public Responses.Message disableMfa(@Valid @RequestBody Requests.MfaCode request) {
    auth.disableMfa(CurrentUser.userId(), request.code());
    return new Responses.Message("Two-step sign-in is off.");
  }

  @AuthenticatedOnly
  @PostMapping("/step-up")
  public Responses.Message stepUp(@Valid @RequestBody Requests.StepUp request) {
    var principal = CurrentUser.require();
    java.time.Duration window = stepUpWindow(request.rememberMinutes());
    auth.stepUp(principal.userId(), principal.sessionId(), request.password(), window);
    if (request.rememberMinutes() != null && request.rememberMinutes() > 0) {
      int minutes = request.rememberMinutes();
      String span = minutes >= 60 ? (minutes / 60) + (minutes == 60 ? " hour" : " hours")
          : minutes + " minutes";
      return new Responses.Message("Confirmed. Sensitive actions won't ask again for " + span + ".");
    }
    return new Responses.Message("Re-authenticated. High-risk actions are unlocked briefly.");
  }

  @AuthenticatedOnly
  @PostMapping("/logout")
  public ResponseEntity<Responses.Message> logout() {
    var principal = CurrentUser.require();
    auth.logout(principal.userId(), principal.sessionId());
    return ResponseEntity.ok()
        .header(HttpHeaders.SET_COOKIE, cookies.clear().toString())
        .body(new Responses.Message("Signed out."));
  }

  @AuthenticatedOnly
  @PostMapping("/logout-everywhere")
  public ResponseEntity<Responses.Message> logoutEverywhere() {
    auth.logoutEverywhere(CurrentUser.userId());
    return ResponseEntity.ok()
        .header(HttpHeaders.SET_COOKIE, cookies.clear().toString())
        .body(new Responses.Message("Signed out on every device."));
  }

  @AuthenticatedOnly
  @GetMapping("/sessions")
  public List<SessionDto> sessions() {
    var principal = CurrentUser.require();
    return auth.sessions(principal.userId(), principal.sessionId());
  }

  @AuthenticatedOnly
  @DeleteMapping("/sessions/{id}")
  public Responses.Message revokeSession(@PathVariable UUID id) {
    auth.revokeSession(CurrentUser.userId(), id);
    return new Responses.Message("Session revoked.");
  }

  /**
   * Always answers the same way, whether or not the address is registered: a differing response
   * would turn this endpoint into an account-enumeration oracle.
   */
  @PublicEndpoint
  @PostMapping("/recover")
  public Responses.Message requestRecovery(@Valid @RequestBody Requests.RecoverRequest request,
                                           HttpServletRequest http) {
    auth.requestPasswordReset(request.email(), clientKey(http)).ifPresent(issued -> {
      var sender = mail.getIfAvailable();
      if (sender == null) {
        log.warn("A password reset was requested but no mail sender is configured");
        return;
      }
      // Sent off the request thread: a slow or failing mail server must not make the answer for
      // a real account look different from the answer for an unknown one. Mailed to the address
      // on record, not the one typed in the form.
      Thread.ofVirtual().start(() -> {
        try {
          sender.send(issued.sendTo(), "Reset your Jizza password",
              "Use this code to set a new password. It is valid for 30 minutes.\n\n"
                  + issued.token());
        } catch (RuntimeException e) {
          log.warn("Could not send a password reset email", e);
        }
      });
    });
    return new Responses.Message(
        "If that address has an account, a reset link is on its way.");
  }

  /** The emailed confirmation link's page posts its token here. */
  @PublicEndpoint
  @PostMapping("/verify-email")
  public Responses.Message verifyEmail(@Valid @RequestBody Requests.VerifyEmail request) {
    emailVerification.verify(request.token());
    return new Responses.Message("Email confirmed.");
  }

  @AuthenticatedOnly
  @PostMapping("/verify-email/resend")
  public Responses.Message resendVerification() {
    emailVerification.resend(CurrentUser.userId());
    return new Responses.Message("If your email still needs confirming, a new link is on its way.");
  }

  @PublicEndpoint
  @PostMapping("/recover/complete")
  public Responses.Message completeRecovery(@Valid @RequestBody Requests.RecoverComplete request) {
    auth.resetPassword(request.token(), request.newPassword());
    return new Responses.Message("Password changed. Sign in again.");
  }

  @AuthenticatedOnly
  @PostMapping("/password")
  @com.jizza.engine.api.util.StepUpRequired
  public Responses.Message changePassword(@Valid @RequestBody Requests.ChangePassword request) {
    var principal = CurrentUser.require();
    auth.changePassword(principal.userId(), principal.sessionId(), request.currentPassword(),
        request.newPassword());
    return new Responses.Message("Password changed. Other devices were signed out.");
  }

  /** Auto-approve windows the step-up dialog offers. */
  private static final java.util.Set<Integer> REMEMBER_MINUTES = java.util.Set.of(15, 60, 180);

  /**
   * Without "Auto-approve" (0) the confirmation covers the action that asked for it, plus a short
   * grace for the retried request and anything it starts straight away; then Jizza asks again.
   */
  private static final java.time.Duration ONE_ACTION = java.time.Duration.ofMinutes(2);

  private static java.time.Duration stepUpWindow(Integer rememberMinutes) {
    if (rememberMinutes == null) return null;
    if (rememberMinutes == 0) return ONE_ACTION;
    if (!REMEMBER_MINUTES.contains(rememberMinutes)) {
      throw new com.jizza.engine.api.error.ValidationException(
          "rememberMinutes must be 0, 15, 60 or 180");
    }
    return java.time.Duration.ofMinutes(rememberMinutes);
  }

  private String deviceOf(HttpServletRequest request) {
    String agent = request.getHeader(HttpHeaders.USER_AGENT);
    if (agent == null) return null;
    return agent.length() <= 250 ? agent : agent.substring(0, 250);
  }

  private InetAddress ipOf(HttpServletRequest request) {
    try {
      return InetAddress.getByName(request.getRemoteAddr());
    } catch (UnknownHostException | SecurityException e) {
      return null;
    }
  }

  private String clientKey(HttpServletRequest request) {
    return request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
  }
}
