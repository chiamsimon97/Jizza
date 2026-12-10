package com.jizza.engine.api.reach;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ReachLadderTest {

  @Test
  void hostsOfOneDomainMeetUnderOneKey() {
    assertThat(AppKeys.of("https://mcp.kite.trade/mcp")).isEqualTo("kite.trade");
    assertThat(AppKeys.of("https://api.kite.trade")).isEqualTo("kite.trade");
    assertThat(AppKeys.of("https://www.irctc.co.in/nget/train-search")).isEqualTo("irctc.co.in");
    assertThat(AppKeys.of("zoho.com/crm")).isEqualTo("zoho.com");
  }

  @Test
  void namesDropWordsAboutTheWayIn() {
    assertThat(AppKeys.of("Zoho CRM API")).isEqualTo("zoho-crm");
    assertThat(AppKeys.of("Notion MCP server")).isEqualTo("notion");
    assertThat(AppKeys.of("  ")).isNull();
    assertThat(AppKeys.of("http://192.168.0.10:8080")).isNull();
  }

  @Test
  void labelsReadAsNames() {
    assertThat(AppKeys.label("kite.trade")).isEqualTo("Kite");
    assertThat(AppKeys.label("google-sheets")).isEqualTo("Google Sheets");
  }

  @Test
  void ladderIsMcpThenApiThenRpa() {
    assertThat(ReachLadder.order(Set.of(ReachMethod.RPA, ReachMethod.API, ReachMethod.MCP), null))
        .containsExactly(ReachMethod.MCP, ReachMethod.API, ReachMethod.RPA);
  }

  @Test
  void aPinMovesItsWayFirstAndAnExclusivePinStandsAlone() {
    var all = Set.of(ReachMethod.RPA, ReachMethod.API, ReachMethod.MCP);
    assertThat(ReachLadder.order(all, new ReachPins.Pin(ReachMethod.RPA, false)))
        .containsExactly(ReachMethod.RPA, ReachMethod.MCP, ReachMethod.API);
    assertThat(ReachLadder.order(all, new ReachPins.Pin(ReachMethod.API, true)))
        .containsExactly(ReachMethod.API);
  }

  @Test
  void aPinForAMissingWayChangesNothing() {
    assertThat(ReachLadder.order(Set.of(ReachMethod.API), new ReachPins.Pin(ReachMethod.MCP, true)))
        .isEqualTo(List.of(ReachMethod.API));
  }
}
