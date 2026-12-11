package com.jizza.engine.api.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RedactionTest {

  @Test
  void scrubsBearerTokens() {
    String out = Redaction.scrub("calling with Authorization: Bearer ya29.A0ARrdaM-longtokenvalue");
    assertThat(out).doesNotContain("ya29.A0ARrdaM-longtokenvalue").contains(Redaction.MASK);
  }

  @Test
  void scrubsJsonCredentialFields() {
    String out = Redaction.scrub("{\"access_token\":\"abc123\",\"client_secret\":\"shhh\",\"ok\":true}");
    assertThat(out).doesNotContain("abc123").doesNotContain("shhh").contains("\"ok\":true");
  }

  @Test
  void scrubsQueryStringCredentials() {
    assertThat(Redaction.scrub("https://x/y?api_key=SUPERSECRET&a=1")).doesNotContain("SUPERSECRET");
  }

  @Test
  void detectsSecretLikeContent() {
    assertThat(Redaction.containsSecretLike("sk-abcdefghijklmnopqrstuvwx")).isTrue();
    assertThat(Redaction.containsSecretLike("a perfectly ordinary sentence")).isFalse();
    assertThat(Redaction.containsSecretLike(Redaction.scrub("Bearer aaaaaaaaaaaaaaaaaaaa"))).isFalse();
  }

  @Test
  void scrubsTheFieldsThatUsedToSlipThrough() {
    String out = Redaction.scrub("{\"verifyConfig\":{\"secret\":\"whsec-1\",\"signingSecret\":\"s2\"},"
        + "\"x-api-key\":\"k3\",\"cookie\":\"JIZZA_SESSION=abc\",\"set-cookie\":\"a=b\","
        + "\"token\":\"tok_0123456789abcdef\"}");
    assertThat(out).doesNotContain("whsec-1").doesNotContain("\"s2\"").doesNotContain("k3")
        .doesNotContain("JIZZA_SESSION=abc").doesNotContain("a=b").doesNotContain("tok_0123456789abcdef");
    assertThat(Redaction.scrub("https://x/y?secret=S3CR3T&a=1")).doesNotContain("S3CR3T");
    assertThat(Redaction.scrub("GET /\nCookie: JIZZA_SESSION=abcdef\nX-Api-Key: 0123456789abcdefXYZ"))
        .doesNotContain("abcdef").doesNotContain("0123456789abcdefXYZ");
  }

  @Test
  void leavesOrdinaryWordsThatShareThoseNamesAlone() {
    assertThat(Redaction.scrub("{\"token\":\"ETH\"}")).contains("ETH");
    assertThat(Redaction.scrub("Recipe\ncookie: flour and sugar")).contains("flour and sugar");
  }
}
