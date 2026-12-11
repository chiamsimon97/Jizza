package com.jizza.platform.api.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** The body limit holds even when the request declares no length (chunked transfer). */
class BodySizeLimitFilterTest {

  private final BodySizeLimitFilter filter = new BodySizeLimitFilter(1024);

  private static MockHttpServletRequest chunked(int bytes) {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/webhooks/abc") {
      @Override public long getContentLengthLong() { return -1; }
      @Override public int getContentLength() { return -1; }
    };
    request.setRequestURI("/api/webhooks/abc");
    request.setContentType("application/json");
    request.setContent(new byte[bytes]);
    return request;
  }

  @Test
  void aLargeBodyWithNoDeclaredLengthStopsAtTheLimit() {
    MockHttpServletResponse response = new MockHttpServletResponse();
    assertThatThrownBy(() -> filter.doFilter(chunked(5000), response,
        (req, res) -> req.getInputStream().readAllBytes()))
        .isInstanceOf(BodySizeLimitFilter.TooLargeException.class);
  }

  @Test
  void aSmallBodyWithNoDeclaredLengthIsReadWhole() throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();
    int[] read = {0};
    filter.doFilter(chunked(500), response,
        (req, res) -> read[0] = req.getInputStream().readAllBytes().length);
    assertThat(read[0]).isEqualTo(500);
  }

  @Test
  void aDeclaredLengthOverTheLimitIsRefusedBeforeReading() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/webhooks/abc");
    request.setRequestURI("/api/webhooks/abc");
    request.setContentType("application/json");
    request.setContent("x".repeat(2000).getBytes(StandardCharsets.UTF_8));
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(request, response, (req, res) -> { throw new AssertionError("read"); });
    assertThat(response.getStatus()).isEqualTo(413);
  }
}
