package com.jizza.engine.security.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Refuses to start a production server that still carries the development defaults.
 *
 * <p>application.yml is set up so a laptop runs with no configuration: plain-HTTP cookies, the
 * database password {@code jizza}, any browser extension allowed to call the device API. Those are
 * fine on localhost and dangerous anywhere else, so a server that says it is production must
 * replace them. A server is production when it runs with the {@code prod} (or {@code production})
 * profile, with {@code jizza.production=true} ({@code JIZZA_PRODUCTION}), or with
 * {@code jizza.security.require-https=true}. Nothing changes for a server that says none of these.
 */
@Component
public class ProductionSafetyCheck implements InitializingBean {

  /** The development database password from application.yml. */
  static final String DEFAULT_DB_PASSWORD = "jizza";

  private final Environment env;
  private final SecurityProperties props;

  public ProductionSafetyCheck(Environment env, SecurityProperties props) {
    this.env = env;
    this.props = props;
  }

  @Override
  public void afterPropertiesSet() {
    if (!isProduction(env)) return;
    List<String> problems = problems(props, env.getProperty("spring.datasource.password"));
    if (!problems.isEmpty()) {
      throw new IllegalStateException("Refusing to start in production with development settings: "
          + String.join("; ", problems));
    }
  }

  static boolean isProduction(Environment env) {
    boolean profile = Arrays.stream(env.getActiveProfiles())
        .map(p -> p.toLowerCase(Locale.ROOT))
        .anyMatch(p -> p.equals("prod") || p.equals("production"));
    return profile
        || env.getProperty("jizza.production", Boolean.class, false)
        || env.getProperty("jizza.security.require-https", Boolean.class, false);
  }

  /** Every development default still in place, each as the fix the operator needs to make. */
  static List<String> problems(SecurityProperties props, String dbPassword) {
    List<String> problems = new ArrayList<>();
    if (dbPassword == null || dbPassword.isBlank() || DEFAULT_DB_PASSWORD.equals(dbPassword)) {
      problems.add("set JIZZA_DB_PASSWORD to the database's real password");
    }
    if (!props.getSession().isCookieSecure()) {
      problems.add("set JIZZA_COOKIE_SECURE=true (serve Jizza over HTTPS)");
    }
    for (String pattern : props.getCors().getAgentOriginPatterns()) {
      if (pattern != null && pattern.contains("*")) {
        problems.add("set JIZZA_AGENT_ORIGIN_PATTERNS to the extension's exact origin, such as "
            + "chrome-extension://<extension id>, not " + pattern);
        break;
      }
    }
    if (blank(props.getKeystorePath()) && blank(props.getMasterKeyFile())
        && !blank(props.getMasterKey())) {
      problems.add("keep the master key in a keystore or key file, not JIZZA_MASTER_KEY");
    }
    return problems;
  }

  private static boolean blank(String value) {
    return value == null || value.isBlank();
  }
}
