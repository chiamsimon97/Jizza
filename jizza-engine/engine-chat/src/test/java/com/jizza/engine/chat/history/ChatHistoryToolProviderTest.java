package com.jizza.engine.chat.history;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.format.DateTimeParseException;
import org.junit.jupiter.api.Test;

class ChatHistoryToolProviderTest {

  @Test
  void anyOfThePlainWordsMatches() {
    assertThat(ChatHistoryToolProvider.orQuery("Product launch BUDGET, launch?"))
        .isEqualTo("product or launch or budget");
  }

  @Test
  void webSearchSyntaxInTheWordsChangesNothing() {
    assertThat(ChatHistoryToolProvider.orQuery("\"budget\" -hotel or a"))
        .isEqualTo("budget or hotel");
    assertThat(ChatHistoryToolProvider.orQuery("  ?! ")).isEmpty();
  }

  @Test
  void keepsAtMostTwelveWords() {
    assertThat(ChatHistoryToolProvider.orQuery("a1 b2 c3 d4 e5 f6 g7 h8 i9 j10 k11 l12 m13 n14").split(" or "))
        .hasSize(ChatHistoryToolProvider.MAX_WORDS);
  }

  @Test
  void untilIncludesTheWholeDay() {
    assertThat(ChatHistoryToolProvider.day("2026-11-30", false).toInstant().toString())
        .isEqualTo("2026-11-30T00:00:00Z");
    assertThat(ChatHistoryToolProvider.day("2026-11-30", true).toInstant().toString())
        .isEqualTo("2026-12-01T00:00:00Z");
    assertThat(ChatHistoryToolProvider.day("", true)).isNull();
    assertThatThrownBy(() -> ChatHistoryToolProvider.day("last month", false))
        .isInstanceOf(DateTimeParseException.class);
  }
}
