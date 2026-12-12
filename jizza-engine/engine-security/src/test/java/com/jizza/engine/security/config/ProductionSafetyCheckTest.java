package com.jizza.engine.security.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class ProductionSafetyCheckTest {

  /** The settings application.yml gives a laptop with nothing configured. */
  private static SecurityProperties laptopDefaults() {
    SecurityProperties props = new SecurityProperties();
    props.getSession().setCookieSecure(false);
    props.getCors().setAgentOriginPatterns(List.of("chrome-extension://*"));
    props.setMasterKeyFile("/home/me/.jizza/master.key");
    return props;
  }

  private static MockEnvironment env(String key, String value) {
    MockEnvironment env = new MockEnvironment().withProperty("spring.datasource.password", "jizza");
    if (key != null) env.setProperty(key, value);
    return env;
  }

  @Test
  void aLaptopWithTheDevelopmentDefaultsStartsAsToday() {
    assertThatCode(() -> new ProductionSafetyCheck(env(null, null), laptopDefaults())
        .afterPropertiesSet()).doesNotThrowAnyException();
  }

  @Test
  void productionRefusesEveryDevelopmentDefault() {
    SecurityProperties props = laptopDefaults();
    props.setMasterKeyFile("");
    props.setMasterKey("ZmFrZQ==");
    assertThatThrownBy(() -> new ProductionSafetyCheck(env("jizza.production", "true"), props)
        .afterPropertiesSet())
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("JIZZA_DB_PASSWORD")
        .hasMessageContaining("JIZZA_COOKIE_SECURE")
        .hasMessageContaining("JIZZA_AGENT_ORIGIN_PATTERNS")
        .hasMessageContaining("JIZZA_MASTER_KEY");
  }

  @Test
  void theProdProfileAndRequireHttpsAlsoMeanProduction() {
    MockEnvironment prod = env(null, null);
    prod.setActiveProfiles("prod");
    assertThat(ProductionSafetyCheck.isProduction(prod)).isTrue();
    assertThat(ProductionSafetyCheck.isProduction(env("jizza.security.require-https", "true")))
        .isTrue();
    assertThat(ProductionSafetyCheck.isProduction(env(null, null))).isFalse();
  }

  @Test
  void aProperlyConfiguredProductionServerStarts() {
    SecurityProperties props = laptopDefaults();
    props.getSession().setCookieSecure(true);
    props.getCors().setAgentOriginPatterns(List.of("chrome-extension://abcdefghijklmnop"));
    MockEnvironment env = env("jizza.production", "true");
    env.setProperty("spring.datasource.password", "a-real-password");
    assertThatCode(() -> new ProductionSafetyCheck(env, props).afterPropertiesSet())
        .doesNotThrowAnyException();
  }
}
