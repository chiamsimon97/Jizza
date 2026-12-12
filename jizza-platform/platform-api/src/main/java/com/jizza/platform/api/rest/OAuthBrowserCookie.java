package com.jizza.platform.api.rest;

import com.jizza.engine.connectors.config.ConnectorProperties;
import com.jizza.engine.security.config.SecurityProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * The cookie that ties an OAuth handshake to the browser that started it.
 *
 * <p>Starting a connection (or an MCP server's sign-in) gives the browser the handshake's state in
 * an HttpOnly cookie. The provider's callback then only completes in a browser holding that cookie,
 * so a provider link sent on to someone else cannot attach their account to the starter's
 * connection. The cookie is SameSite=Lax because the callback arrives as a top-level redirect from
 * the provider's site, which a Strict cookie (like the session's) would not ride along with.
 *
 * <p>Like the session cookie it takes the {@code __Host-} prefix whenever cookies are Secure.
 */
@Component
public class OAuthBrowserCookie {

  /** Each kind of handshake keeps its own cookie so starting one does not cancel the other. */
  public enum Kind {
    CONNECTION("JIZZA_OAUTH"),
    MCP("JIZZA_MCP_OAUTH");

    private final String baseName;

    Kind(String baseName) {
      this.baseName = baseName;
    }
  }

  private static final int MAX_STATE_LENGTH = 256;

  private final SecurityProperties security;
  private final ConnectorProperties connectors;

  public OAuthBrowserCookie(SecurityProperties security, ConnectorProperties connectors) {
    this.security = security;
    this.connectors = connectors;
  }

  public String cookieName(Kind kind) {
    return security.getSession().isCookieSecure() ? "__Host-" + kind.baseName : kind.baseName;
  }

  /** Gives the starting browser the state carried in the provider link it is about to open. */
  public void issueFor(URI authorizeUrl, Kind kind, HttpServletResponse response) {
    String state = stateOf(authorizeUrl);
    if (state == null) return;
    response.addHeader(HttpHeaders.SET_COOKIE,
        base(kind, state).maxAge(connectors.getStateTtl()).build().toString());
  }

  /** The state this browser holds for {@code kind}, or null when it has none. */
  public String read(HttpServletRequest request, Kind kind) {
    if (request.getCookies() == null) return null;
    for (var cookie : request.getCookies()) {
      if (cookieName(kind).equals(cookie.getName())) {
        String value = cookie.getValue();
        if (value == null || value.isBlank() || value.length() > MAX_STATE_LENGTH) return null;
        return value;
      }
    }
    return null;
  }

  /** The handshake is over (either way), so the browser forgets the state. */
  public void clear(Kind kind, HttpServletResponse response) {
    response.addHeader(HttpHeaders.SET_COOKIE, base(kind, "").maxAge(0).build().toString());
  }

  private ResponseCookie.ResponseCookieBuilder base(Kind kind, String value) {
    return ResponseCookie.from(cookieName(kind), value)
        .httpOnly(true)
        .secure(security.getSession().isCookieSecure())
        .sameSite("Lax")
        .path("/");
  }

  static String stateOf(URI authorizeUrl) {
    if (authorizeUrl == null) return null;
    return UriComponentsBuilder.fromUri(authorizeUrl).build().getQueryParams().getFirst("state");
  }
}
