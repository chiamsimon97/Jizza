package com.jizza.platform.api.rest;

import static org.assertj.core.api.Assertions.assertThat;

import com.jizza.engine.connectors.config.ConnectorProperties;
import com.jizza.engine.security.config.SecurityProperties;
import jakarta.servlet.http.Cookie;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class OAuthBrowserCookieTest {

  private OAuthBrowserCookie cookie(boolean secure) {
    SecurityProperties security = new SecurityProperties();
    security.getSession().setCookieSecure(secure);
    return new OAuthBrowserCookie(security, new ConnectorProperties());
  }

  @Test
  void theStartingBrowserGetsTheLinksStateInALaxHttpOnlyCookie() {
    var response = new MockHttpServletResponse();
    cookie(true).issueFor(URI.create("https://auth.example.com/authorize?client_id=a&state=s-123"),
        OAuthBrowserCookie.Kind.CONNECTION, response);
    String header = response.getHeader("Set-Cookie");
    assertThat(header).startsWith("__Host-JIZZA_OAUTH=s-123").contains("HttpOnly")
        .contains("Secure").contains("SameSite=Lax").contains("Path=/");
  }

  @Test
  void onPlainHttpDevelopmentTheCookieDropsThePrefix() {
    var response = new MockHttpServletResponse();
    cookie(false).issueFor(URI.create("http://localhost/authorize?state=s-1"),
        OAuthBrowserCookie.Kind.MCP, response);
    assertThat(response.getHeader("Set-Cookie")).startsWith("JIZZA_MCP_OAUTH=s-1")
        .doesNotContain("Secure");
  }

  @Test
  void readsOnlyItsOwnKindsCookie() {
    var request = new MockHttpServletRequest();
    request.setCookies(new Cookie("JIZZA_OAUTH", "s-1"));
    assertThat(cookie(false).read(request, OAuthBrowserCookie.Kind.CONNECTION)).isEqualTo("s-1");
    assertThat(cookie(false).read(request, OAuthBrowserCookie.Kind.MCP)).isNull();
    assertThat(cookie(false).read(new MockHttpServletRequest(), OAuthBrowserCookie.Kind.MCP))
        .isNull();
  }
}
