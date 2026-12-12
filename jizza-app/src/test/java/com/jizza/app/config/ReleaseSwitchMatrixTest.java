package com.jizza.app.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.DefaultResourceLoader;

/**
 * The prod profile carries the first release's switch matrix (docs/release/RELEASE_PLAN.md
 * section 4, decision D3; backlog T06), while the default profile keeps every unfinished area off.
 */
class ReleaseSwitchMatrixTest {

  private static final Map<String, Boolean> RELEASE = Map.ofEntries(
      Map.entry("jizza.org-blueprints.enabled", true),
      Map.entry("jizza.org-mode.enabled", true),
      Map.entry("jizza.reach.ladder.enabled", true),
      Map.entry("jizza.health.enabled", true),
      Map.entry("jizza.finance.enabled", true),
      Map.entry("jizza.professional.enabled", true),
      Map.entry("jizza.modules.enabled", false),
      Map.entry("jizza.webauto.record-with-jizza.enabled", false),
      Map.entry("jizza.security.registration.allow-additional-users", false));

  private static StandardEnvironment load(String... profiles) {
    StandardEnvironment env = new StandardEnvironment();
    // Only application.yml decides here, not the machine running the test.
    env.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
    env.setActiveProfiles(profiles);
    ConfigDataEnvironmentPostProcessor.applyTo(env, new DefaultResourceLoader(), null, java.util.List.of(profiles));
    return env;
  }

  @Test
  void theProdProfileSetsTheReleaseSwitchMatrix() {
    StandardEnvironment env = load("prod");
    RELEASE.forEach((key, value) ->
        assertThat(env.getProperty(key, Boolean.class)).as(key).isEqualTo(value));
  }

  @Test
  void withoutTheProdProfileTheUnfinishedAreasStayOff() {
    StandardEnvironment env = load();
    assertThat(env.getProperty("jizza.health.enabled", Boolean.class)).isFalse();
    assertThat(env.getProperty("jizza.finance.enabled", Boolean.class)).isFalse();
    assertThat(env.getProperty("jizza.org-mode.enabled", Boolean.class)).isFalse();
    assertThat(env.getProperty("jizza.modules.enabled", Boolean.class)).isFalse();
  }
}
