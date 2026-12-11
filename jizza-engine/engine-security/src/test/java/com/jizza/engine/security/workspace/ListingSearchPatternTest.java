package com.jizza.engine.security.workspace;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** JZ-I1: a % or _ typed into a listing or account search matches itself, not everything. */
class ListingSearchPatternTest {

  @Test
  void wildcardsAreEscaped() {
    assertThat(JdbcPublicListingStore.contains(" 100%_off ")).isEqualTo("%100\\%\\_off%");
    assertThat(JdbcPublicListingStore.contains("a\\b")).isEqualTo("%a\\\\b%");
  }

  @Test
  void plainTextIsUnchanged() {
    assertThat(JdbcPublicListingStore.contains("Acme")).isEqualTo("%Acme%");
  }
}
