package com.jizza.engine.infra.observability;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestIdFilterTest {

  private final RequestIdFilter filter = new RequestIdFilter();

  private String run(String header) throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/x");
    if (header != null) request.addHeader(RequestIdFilter.HEADER, header);
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicReference<String> inMdc = new AtomicReference<>();
    filter.doFilter(request, response, (req, res) -> inMdc.set(MDC.get(RequestIdFilter.MDC_KEY)));
    assertThat(response.getHeader(RequestIdFilter.HEADER)).isEqualTo(inMdc.get());
    return inMdc.get();
  }

  @Test
  void keepsAWellFormedCallerId() throws Exception {
    assertThat(run("abc-123_x.y")).isEqualTo("abc-123_x.y");
  }

  @Test
  void replacesAnIdThatWouldForgeALogLine() throws Exception {
    String forged = "abc\r\n2026-12-11 INFO admin signed in";
    String used = run(forged);
    assertThat(used).isNotEqualTo(forged).doesNotContain("\n").matches("[0-9a-f-]{36}");
  }

  @Test
  void replacesIdsWithOtherCharactersOrTooLong() throws Exception {
    assertThat(run("a b")).matches("[0-9a-f-]{36}");
    assertThat(run("<script>")).matches("[0-9a-f-]{36}");
    assertThat(run("x".repeat(65))).matches("[0-9a-f-]{36}");
    assertThat(run("")).matches("[0-9a-f-]{36}");
    assertThat(run(null)).matches("[0-9a-f-]{36}");
  }
}
