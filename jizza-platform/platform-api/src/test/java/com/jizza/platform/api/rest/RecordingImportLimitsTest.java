package com.jizza.platform.api.rest;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.jizza.engine.api.error.ValidationException;
import com.jizza.platform.usecase.webauto.WebAutomationUseCase;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

/** Recorder Phase 3: a recording file is refused before it is read when it is too large or not JSON. */
class RecordingImportLimitsTest {

  private final WebAutomationUseCase web = mock(WebAutomationUseCase.class);
  private final WebAutomationController controller = new WebAutomationController(web);

  private static MockHttpServletRequest posted(byte[] body) {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/web/recordings/import");
    request.setContentType("application/json");
    request.setContent(body);
    return request;
  }

  @Test
  void aFileOverOneMegabyteIsRefused() {
    byte[] big = new byte[1024 * 1024 + 1];
    java.util.Arrays.fill(big, (byte) ' ');
    assertThatThrownBy(() -> controller.importRecording(posted(big)))
        .isInstanceOf(ValidationException.class).hasMessage("A recording file can be at most 1 MB");

    // Without a length said up front, it is still read no further than the limit.
    MockHttpServletRequest unsized = posted(big);
    unsized.removeHeader("Content-Length");
    assertThatThrownBy(() -> controller.importRecording(new jakarta.servlet.http.HttpServletRequestWrapper(unsized) {
      @Override
      public long getContentLengthLong() {
        return -1;
      }
    })).isInstanceOf(ValidationException.class).hasMessage("A recording file can be at most 1 MB");
    verify(web, never()).importRecording(any(), any());
  }

  @Test
  void aFileThatIsNotJsonOrHoldsNoObjectIsRefused() {
    assertThatThrownBy(() -> controller.importRecording(posted("{\"steps\": [".getBytes(StandardCharsets.UTF_8))))
        .isInstanceOf(ValidationException.class).hasMessageContaining("not JSON");
    assertThatThrownBy(() -> controller.importRecording(posted("[1, 2]".getBytes(StandardCharsets.UTF_8))))
        .isInstanceOf(ValidationException.class).hasMessageContaining("holds no steps");
    assertThatThrownBy(() -> controller.importRecording(posted(new byte[0])))
        .isInstanceOf(ValidationException.class).hasMessageContaining("Choose a recording file");
    verify(web, never()).importRecording(any(), any());
  }
}
