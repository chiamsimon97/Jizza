package com.jizza.engine.security.session;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Turns the session cookie into an authenticated principal. Every request re-validates the session
 * against the database, so "log out everywhere" takes effect on the very next call.
 */
@Component
public class SessionAuthenticationFilter extends OncePerRequestFilter {

  private final SessionCookies cookies;
  private final SessionService sessions;
  private final com.jizza.engine.security.authz.ActiveWorkspaceResolver workspaces;
  private final com.jizza.engine.persistence.repository.UserRepository users;

  /** The authority that may read metrics and health details (management.endpoint.health.roles). */
  public static final String OPERATOR = "OPERATOR";

  public SessionAuthenticationFilter(SessionCookies cookies, SessionService sessions,
                                     com.jizza.engine.security.authz.ActiveWorkspaceResolver workspaces,
                                     com.jizza.engine.persistence.repository.UserRepository users) {
    this.cookies = cookies;
    this.sessions = sessions;
    this.workspaces = workspaces;
    this.users = users;
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                  FilterChain chain) throws ServletException, IOException {
    if (SecurityContextHolder.getContext().getAuthentication() == null) {
      cookies.read(request)
          .flatMap(sessions::validateAndTouch)
          .ifPresent(session -> {
            var principal = new JizzaPrincipal(session.getUserId(), session.getId(),
                session.getStepUpAt(), session.isMfaSatisfied(), workspaces.resolve(session));
            var auth = new UsernamePasswordAuthenticationToken(principal, null,
                operator(request, principal)
                    ? List.of(new SimpleGrantedAuthority("ROLE_USER"),
                        new SimpleGrantedAuthority("ROLE_" + OPERATOR))
                    : List.of(new SimpleGrantedAuthority("ROLE_USER")));
            SecurityContextHolder.getContext().setAuthentication(auth);
          });
    }
    chain.doFilter(request, response);
  }

  /**
   * Metrics and health details are for the super admin only, and only from a session that passed
   * two-step sign-in. Looked up only for the actuator's paths, so other requests cost nothing more.
   */
  boolean operator(HttpServletRequest request, JizzaPrincipal principal) {
    String path = request.getRequestURI().substring(request.getContextPath().length());
    if (!path.startsWith("/actuator/") || !principal.mfaSatisfied()) return false;
    return users.findById(principal.userId())
        .map(u -> u.getPlatformRole() == com.jizza.engine.api.enums.PlatformRole.SUPER_ADMIN)
        .orElse(false);
  }
}
