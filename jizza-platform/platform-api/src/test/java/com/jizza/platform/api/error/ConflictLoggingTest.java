package com.jizza.platform.api.error;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockHttpServletRequest;

class ConflictLoggingTest {

  private final Logger logger = (Logger) LoggerFactory.getLogger(GlobalExceptionHandler.class);
  private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
  private Level before;

  @BeforeEach
  void attach() {
    before = logger.getLevel();
    logger.setLevel(Level.INFO);
    appender.start();
    logger.addAppender(appender);
  }

  @AfterEach
  void detach() {
    logger.detachAppender(appender);
    logger.setLevel(before);
  }

  @Test
  void theDatabasesConstraintTextAndValuesAreNotLoggedAtInfo() {
    var e = new DataIntegrityViolationException("duplicate key value violates unique constraint "
        + "\"users_email_key\" Detail: Key (email)=(someone@example.com) already exists.");

    var problem = new GlobalExceptionHandler().handleConflict(e, new MockHttpServletRequest("POST", "/api/x"));

    assertThat(problem.getStatus()).isEqualTo(409);
    assertThat(appender.list).isNotEmpty();
    assertThat(appender.list).allSatisfy(event -> assertThat(event.getFormattedMessage())
        .doesNotContain("someone@example.com").doesNotContain("users_email_key"));
  }
}
