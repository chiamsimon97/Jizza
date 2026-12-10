package com.jizza.platform.usecase.organization;

import static org.assertj.core.api.Assertions.assertThat;

import com.jizza.engine.api.util.Json;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OrgLentToolProviderTest {

  @Test
  void theJobItIsForIsAddedToTheToolsOwnSchema() {
    var own = Json.read("{\"type\":\"object\",\"properties\":{\"summary\":{\"type\":\"string\"}},\"required\":[\"summary\"]}");
    var schema = OrgLentToolProvider.schema(own);
    assertThat(schema.path("properties").has("summary")).isTrue();
    assertThat(schema.path("properties").has("orgJobId")).isTrue();
    assertThat(schema.path("required").toString()).isEqualTo("[\"summary\",\"orgJobId\"]");
    // The source's schema is not changed.
    assertThat(own.path("properties").has("orgJobId")).isFalse();
    assertThat(OrgLentToolProvider.schema(null).path("required").toString()).isEqualTo("[\"orgJobId\"]");
  }

  @Test
  void namesStayShortAndApartFromOtherTools() {
    UUID lend = UUID.fromString("12345678-9abc-def0-1234-56789abcdef0");
    assertThat(OrgLentToolProvider.toolName(lend, "create issue")).isEqualTo("lent_12345678__create_issue");
    String longName = OrgLentToolProvider.toolName(lend, "x".repeat(80));
    assertThat(longName).hasSize(64).startsWith("lent_12345678__");
  }
}
