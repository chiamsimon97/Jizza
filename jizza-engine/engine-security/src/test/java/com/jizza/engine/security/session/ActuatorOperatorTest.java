package com.jizza.engine.security.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.enums.PlatformRole;
import com.jizza.engine.persistence.entity.UserEntity;
import com.jizza.engine.persistence.repository.UserRepository;
import com.jizza.engine.security.authz.ActiveWorkspaceResolver;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

/** Metrics and health details: the super admin only, and only after two-step sign-in. */
class ActuatorOperatorTest {

  private final UserRepository users = mock(UserRepository.class);
  private final SessionAuthenticationFilter filter = new SessionAuthenticationFilter(
      mock(SessionCookies.class), mock(SessionService.class), mock(ActiveWorkspaceResolver.class),
      users);

  private JizzaPrincipal person(PlatformRole role, boolean mfa) {
    UserEntity user = new UserEntity();
    user.setId(UUID.randomUUID());
    user.setPlatformRole(role);
    when(users.findById(user.getId())).thenReturn(Optional.of(user));
    return new JizzaPrincipal(user.getId(), UUID.randomUUID(), null, mfa);
  }

  private static MockHttpServletRequest get(String path) {
    return new MockHttpServletRequest("GET", path);
  }

  @Test
  void onlyTheSuperAdminAfterTwoStepIsAnOperator() {
    assertThat(filter.operator(get("/actuator/metrics"), person(PlatformRole.SUPER_ADMIN, true)))
        .isTrue();
    assertThat(filter.operator(get("/actuator/metrics"), person(PlatformRole.SUPER_ADMIN, false)))
        .isFalse();
    assertThat(filter.operator(get("/actuator/metrics"), person(PlatformRole.NONE, true)))
        .isFalse();
    assertThat(filter.operator(get("/api/chat"), person(PlatformRole.SUPER_ADMIN, true)))
        .isFalse();
  }
}
