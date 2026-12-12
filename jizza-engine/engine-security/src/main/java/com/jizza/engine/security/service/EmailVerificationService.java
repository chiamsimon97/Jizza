package com.jizza.engine.security.service;

import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.error.AuthException;
import com.jizza.engine.api.mail.MailSender;
import com.jizza.engine.api.security.EmailVerification;
import com.jizza.engine.api.util.Hashing;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import com.jizza.engine.persistence.entity.EmailVerificationTokenEntity;
import com.jizza.engine.persistence.entity.UserEntity;
import com.jizza.engine.persistence.repository.EmailVerificationTokenRepository;
import com.jizza.engine.persistence.repository.UserRepository;
import com.jizza.engine.security.config.SecurityProperties;
import com.jizza.engine.security.throttle.LoginThrottle;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Proves that a new account's owner receives mail at its address (JZ-14).
 *
 * <p>The link carries a single-use token after a {@code #}, so it never reaches a server log; the
 * app's page posts it back. Only a hash of the token is stored. Until the address is proven,
 * invitations sent to it are not linked to the account and the super admin role is not granted;
 * signing in and everything else works as before. With {@code verify-email} off, every new account
 * counts as verified at once, which is today's behaviour.
 */
@Service
public class EmailVerificationService implements EmailVerification {

  private static final Logger log = LoggerFactory.getLogger(EmailVerificationService.class);

  private final UserRepository users;
  private final EmailVerificationTokenRepository tokens;
  private final WorkspaceDirectory workspaces;
  private final ObjectProvider<MailSender> mail;
  private final LoginThrottle throttle;
  private final AuditLog audit;
  private final SecurityProperties props;
  private final SecureRandom random = new SecureRandom();
  private ObjectProvider<com.jizza.engine.security.authz.SuperAdminBootstrapper> superAdmin;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setSuperAdmin(
      ObjectProvider<com.jizza.engine.security.authz.SuperAdminBootstrapper> superAdmin) {
    this.superAdmin = superAdmin;
  }

  public EmailVerificationService(UserRepository users, EmailVerificationTokenRepository tokens,
                                  WorkspaceDirectory workspaces, ObjectProvider<MailSender> mail,
                                  LoginThrottle throttle, AuditLog audit, SecurityProperties props) {
    this.users = users;
    this.tokens = tokens;
    this.workspaces = workspaces;
    this.mail = mail;
    this.throttle = throttle;
    this.audit = audit;
    this.props = props;
  }

  public boolean required() {
    return props.getRegistration().isVerifyEmail();
  }

  @Override
  @Transactional(readOnly = true)
  public boolean verified(UUID userId) {
    if (userId == null) return false;
    return users.findById(userId).map(u -> u.getEmailVerifiedAt() != null).orElse(false);
  }

  /**
   * A new account: verified at once when its address is already proven (it came through an
   * invitation's emailed link) or verification is off; otherwise a link is emailed.
   */
  @Transactional
  public void onRegistered(UUID userId, boolean addressProven) {
    if (addressProven || !required()) {
      markVerified(userId);
      return;
    }
    users.findById(userId).ifPresent(this::sendLink);
  }

  @Override
  @Transactional
  public void verify(String token) {
    String hash = Hashing.sha256Hex(token == null ? "" : token.trim());
    EmailVerificationTokenEntity entity = tokens.findByTokenHash(hash)
        .filter(t -> !t.isUsed())
        .filter(t -> t.getExpiresAt().isAfter(Instant.now()))
        .orElseThrow(() -> new AuthException("email-verification",
            "That confirmation link is no longer valid. Ask for a new one from your account."));
    if (tokens.markUsed(entity.getId()) == 0) {
      throw new AuthException("email-verification",
          "That confirmation link is no longer valid. Ask for a new one from your account.");
    }
    markVerified(entity.getUserId());
  }

  @Override
  @Transactional
  public void resend(UUID userId) {
    throttle.check("verify-email:" + userId, 5, Duration.ofHours(1));
    users.findById(userId).filter(u -> u.getEmailVerifiedAt() == null).ifPresent(this::sendLink);
  }

  private void markVerified(UUID userId) {
    users.findById(userId).ifPresent(user -> {
      if (user.getEmailVerifiedAt() != null) return;
      user.setEmailVerifiedAt(Instant.now());
      users.save(user);
      tokens.invalidateAllForUser(userId);
      // Requests sent to this address before it was proven now reach the account.
      workspaces.linkPendingInvitations(user.getEmail(), userId);
      audit.record(userId, ActorType.USER, userId, "auth.email.verified", user.getEmail(), null);
      // The configured super admin's account gets the role as soon as its address is proven.
      if (superAdmin != null && user.getEmail().equalsIgnoreCase(
          props.getSuperAdmin().getEmail().trim())) {
        superAdmin.ifAvailable(b -> b.apply());
      }
    });
  }

  private void sendLink(UserEntity user) {
    byte[] raw = new byte[32];
    random.nextBytes(raw);
    String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    tokens.invalidateAllForUser(user.getId());
    EmailVerificationTokenEntity entity = new EmailVerificationTokenEntity();
    entity.setUserId(user.getId());
    entity.setTokenHash(Hashing.sha256Hex(token));
    entity.setExpiresAt(Instant.now().plus(props.getRegistration().getVerificationLinkLifetime()));
    entity.setUsed(false);
    tokens.save(entity);

    MailSender sender = mail.getIfAvailable();
    if (sender == null) {
      log.warn("An email confirmation link was made but no mail sender is configured");
      return;
    }
    String link = props.getInvitations().getClientBaseUrl().replaceAll("/+$", "")
        + "/verify-email#" + token;
    String to = user.getEmail();
    // Off the request thread, so a slow mail server does not hold up sign-up.
    Thread.ofVirtual().start(() -> {
      try {
        sender.send(to, "Confirm your email for Jizza",
            "Open this link to confirm that this is your email address:\n\n" + link
                + "\n\nIt works once and expires in "
                + props.getRegistration().getVerificationLinkLifetime().toHours() + " hours. "
                + "If you did not create a Jizza account, ignore this message.");
      } catch (RuntimeException e) {
        log.warn("Could not send the email confirmation link", e);
      }
    });
  }
}
