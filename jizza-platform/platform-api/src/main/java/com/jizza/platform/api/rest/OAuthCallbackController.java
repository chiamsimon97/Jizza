package com.jizza.platform.api.rest;

import com.jizza.engine.api.util.PublicEndpoint;
import com.jizza.engine.api.connector.OAuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The public OAuth redirect target (R24).
 *
 * <p>Unauthenticated by necessity: the provider sends the browser here and cannot carry a session
 * cookie (it is SameSite=Strict) or a CSRF token. The single-use, expiring {@code state} is what
 * authenticates the callback instead, and it only completes in the browser that started the
 * handshake, which holds the same state in its {@link OAuthBrowserCookie}.
 *
 * <p>It answers with a small HTML page rather than JSON because a human is looking at it.
 */
@RestController
public class OAuthCallbackController {

  private final OAuthService oauth;
  private final OAuthBrowserCookie browserCookie;

  public OAuthCallbackController(OAuthService oauth, OAuthBrowserCookie browserCookie) {
    this.oauth = oauth;
    this.browserCookie = browserCookie;
  }

  @PublicEndpoint
  @GetMapping("/api/oauth/callback")
  public ResponseEntity<String> callback(@RequestParam(required = false) String state,
                                         @RequestParam(required = false) String code,
                                         @RequestParam(required = false) String error,
                                         @RequestParam(name = "error_description", required = false)
                                         String errorDescription,
                                         HttpServletRequest request,
                                         HttpServletResponse response) {
    String browserState = browserCookie.read(request, OAuthBrowserCookie.Kind.CONNECTION);
    browserCookie.clear(OAuthBrowserCookie.Kind.CONNECTION, response);
    if (error != null) {
      return page(HttpStatus.BAD_REQUEST, "Connection not completed",
          "The service reported: " + escape(error)
              + (errorDescription == null ? "" : " (" + escape(errorDescription) + ")"));
    }
    try {
      var connection = oauth.completeCallback(state, code, browserState);
      return page(HttpStatus.OK, "Connected",
          escape(connection.serviceName()) + " is connected. You can close this tab.");
    } catch (RuntimeException e) {
      // The message is ours, not the provider's body, so nothing sensitive is rendered.
      return page(HttpStatus.BAD_REQUEST, "Connection not completed", escape(e.getMessage()));
    }
  }

  private ResponseEntity<String> page(HttpStatus status, String title, String body) {
    return ResponseEntity.status(status)
        .contentType(MediaType.TEXT_HTML)
        .body("""
            <!doctype html><html lang="en"><head><meta charset="utf-8">
            <title>%s</title></head>
            <body style="font-family:system-ui;margin:4rem auto;max-width:32rem">
            <h1>%s</h1><p>%s</p></body></html>
            """.formatted(title, title, body));
  }

  /** The provider controls these strings, so nothing goes into the page unescaped. */
  private String escape(String value) {
    if (value == null) return "";
    return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&#39;");
  }
}
