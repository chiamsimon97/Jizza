package com.jizza.engine.security.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.enums.PlatformRole;
import com.jizza.engine.api.error.AuthException;
import com.jizza.engine.api.mail.MailSender;
import com.jizza.engine.api.util.Hashing;
import com.jizza.engine.api.workspace.WorkspaceDirectory;
import com.jizza.engine.persistence.entity.EmailVerificationTokenEntity;
import com.jizza.engine.persistence.entity.UserEntity;
import com.jizza.engine.persistence.repository.EmailVerificationTokenRepository;
import com.jizza.engine.persistence.repository.UserRepository;
import com.jizza.engine.security.authz.SuperAdminBootstrapper;
import com.jizza.engine.security.config.SecurityProperties;
import com.jizza.engine.security.throttle.LoginThrottle;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

/** JZ-14: an email address is proven by an emailed, single-use link before it is trusted. */
class EmailVerificationServiceTest {

  private final UserRepository users = mock(UserRepository.class);
  private final EmailVerificationTokenRepository tokens = mock(EmailVerificationTokenRepository.class);
  private final WorkspaceDirectory workspaces = mock(WorkspaceDirectory.class);
  private final MailSender mail = mock(MailSender.class);
  private final AuditLog audit = mock(AuditLog.class);
  private SecurityProperties props;
  private EmailVerificationService service;
  private UserEntity user;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    props = new SecurityProperties();
    props.getInvitations().setClientBaseUrl("https://jizza.test");
    ObjectProvider<MailSender> mailProvider = mock(ObjectProvider.class);
    when(mailProvider.getIfAvailable()).thenReturn(mail);
    service = new EmailVerificationService(users, tokens, workspaces, mailProvider,
        new LoginThrottle(props), audit, props);
    user = new UserEntity();
    user.setId(UUID.randomUUID());
    user.setEmail("new@jizza.test");
    when(users.findById(user.getId())).thenReturn(Optional.of(user));
  }

  private String mailedToken() {
    ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
    verify(mail, timeout(2000)).send(eq("new@jizza.test"), anyString(), body.capture());
    Matcher m = Pattern.compile("https://jizza\\.test/verify-email#([A-Za-z0-9_-]+)")
        .matcher(body.getValue());
    assertThat(m.find()).as(body.getValue()).isTrue();
    return m.group(1);
  }

  @Test
  void aNewAccountIsSentALinkAndIsTrustedOnlyOnceItIsOpened() {
    ArgumentCaptor<EmailVerificationTokenEntity> saved =
        ArgumentCaptor.forClass(EmailVerificationTokenEntity.class);
    service.onRegistered(user.getId(), false);
    assertThat(service.verified(user.getId())).isFalse();
    verify(tokens).save(saved.capture());
    String token = mailedToken();
    // Only a hash is stored.
    assertThat(saved.getValue().getTokenHash()).isEqualTo(Hashing.sha256Hex(token));

    when(tokens.findByTokenHash(Hashing.sha256Hex(token))).thenReturn(Optional.of(saved.getValue()));
    when(tokens.markUsed(any())).thenReturn(1);
    service.verify(token);

    assertThat(user.getEmailVerifiedAt()).isNotNull();
    verify(workspaces).linkPendingInvitations("new@jizza.test", user.getId());
  }

  @Test
  void aSpentOrExpiredLinkIsRefused() {
    EmailVerificationTokenEntity t = new EmailVerificationTokenEntity();
    t.setId(UUID.randomUUID());
    t.setUserId(user.getId());
    t.setExpiresAt(Instant.now().minus(Duration.ofMinutes(1)));
    when(tokens.findByTokenHash(Hashing.sha256Hex("old"))).thenReturn(Optional.of(t));
    assertThatThrownBy(() -> service.verify("old")).isInstanceOf(AuthException.class);

    t.setExpiresAt(Instant.now().plus(Duration.ofHours(1)));
    when(tokens.markUsed(t.getId())).thenReturn(0); // another request spent it first
    assertThatThrownBy(() -> service.verify("old")).isInstanceOf(AuthException.class);
    assertThat(user.getEmailVerifiedAt()).isNull();
    verify(workspaces, never()).linkPendingInvitations(any(), any());
  }

  @Test
  void anAddressProvenByAnInvitationLinkOrWithVerificationOffIsTrustedAtOnce() {
    service.onRegistered(user.getId(), true);
    assertThat(user.getEmailVerifiedAt()).isNotNull();

    UserEntity other = new UserEntity();
    other.setId(UUID.randomUUID());
    other.setEmail("dev@jizza.test");
    when(users.findById(other.getId())).thenReturn(Optional.of(other));
    props.getRegistration().setVerifyEmail(false);
    service.onRegistered(other.getId(), false);
    assertThat(other.getEmailVerifiedAt()).isNotNull();
    verify(mail, never()).send(any(), any(), any());
  }

  @Test
  void theSuperAdminRoleWaitsForTheAddressToBeProven() {
    props.getSuperAdmin().setEmail("new@jizza.test");
    when(users.findAll()).thenReturn(List.of(user));
    SuperAdminBootstrapper bootstrapper = new SuperAdminBootstrapper(users, props, audit);

    bootstrapper.apply();
    assertThat(user.getPlatformRole()).isEqualTo(PlatformRole.NONE);

    @SuppressWarnings("unchecked")
    ObjectProvider<SuperAdminBootstrapper> provider = mock(ObjectProvider.class);
    org.mockito.Mockito.doAnswer(inv -> {
      ((java.util.function.Consumer<SuperAdminBootstrapper>) inv.getArgument(0)).accept(bootstrapper);
      return null;
    }).when(provider).ifAvailable(any());
    service.setSuperAdmin(provider);
    service.onRegistered(user.getId(), true);
    assertThat(user.getPlatformRole()).isEqualTo(PlatformRole.SUPER_ADMIN);
  }
}
