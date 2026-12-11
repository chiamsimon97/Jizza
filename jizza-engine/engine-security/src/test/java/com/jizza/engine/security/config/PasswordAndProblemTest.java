package com.jizza.engine.security.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.jizza.engine.api.util.Json;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

class PasswordAndProblemTest {

  @Test
  void newPasswordHashesUseAtLeastOwaspsArgon2Memory() {
    PasswordEncoder encoder = new SecurityConfig().passwordEncoder();
    String hash = encoder.encode("correct horse battery staple");
    assertThat(hash).startsWith("$argon2id$").contains("m=19456,t=2,p=1");
  }

  @Test
  void hashesMadeWithTheOldSixteenMebibyteSettingStillVerify() {
    String old = Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8().encode("pw-made-before");
    assertThat(old).contains("m=16384");
    PasswordEncoder encoder = new SecurityConfig().passwordEncoder();
    assertThat(encoder.matches("pw-made-before", old)).isTrue();
  }

  @Test
  void aProblemDetailIsValidJsonWhateverItSays() throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();
    SecurityConfig.writeProblem(response, 403, "forbidden", "Forbidden", "a \\ b \"c\"\nd\u0001");
    var body = Json.read(response.getContentAsString());
    assertThat(body.path("detail").asText()).isEqualTo("a \\ b \"c\"\nd\u0001");
    assertThat(body.path("status").asInt()).isEqualTo(403);
  }
}
