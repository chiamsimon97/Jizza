package com.jizza.engine.workflow.forms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.error.RateLimitedException;
import com.jizza.engine.persistence.repository.FormRepository;
import com.jizza.engine.persistence.repository.FormSubmissionRepository;
import com.jizza.engine.persistence.repository.WorkflowRepository;
import com.jizza.engine.workflow.sandbox.JexlSandbox;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

/** Flooding the limiter with made-up clients must not lift a form's own limit. */
class FormThrottleTest {

  @SuppressWarnings("unchecked")
  private final DefaultForms forms = new DefaultForms(mock(FormRepository.class),
      mock(FormSubmissionRepository.class), mock(WorkflowRepository.class),
      mock(ObjectProvider.class), mock(ObjectProvider.class), mock(JexlSandbox.class),
      mock(AuditLog.class));

  @Test
  void aFullFormStaysFullWhenTheLimiterOverflows() {
    UUID busy = UUID.randomUUID();
    for (int i = 0; i < 120; i++) forms.throttle(busy, "client-" + i);
    assertThatThrownBy(() -> forms.throttle(busy, "fresh")).isInstanceOf(RateLimitedException.class);

    // Thousands of other forms and clients push the tracked keys past the cap.
    for (int i = 0; i < DefaultForms.MAX_TRACKED_KEYS; i++) forms.throttle(UUID.randomUUID(), "c" + i);

    assertThat(forms.trackedKeys()).isLessThanOrEqualTo(DefaultForms.MAX_TRACKED_KEYS + 2);
    assertThatThrownBy(() -> forms.throttle(busy, "another-fresh"))
        .isInstanceOf(RateLimitedException.class);
  }
}
