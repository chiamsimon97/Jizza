package com.jizza.platform.usecase.finance.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.finance.FinanceMarket;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.finance.sharing.FinScopeResolver;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * JZ-35: an instrument a user types in is theirs alone. It may not claim an ISIN or an exchange
 * symbol, and nobody else's search or import ever lands on it.
 */
class InstrumentServiceCatalogueTest {

  private final FinanceMarket market = mock(FinanceMarket.class);
  private final InstrumentService service = new InstrumentService(market, new FinScopeResolver(), mock(AuditLog.class));
  private final UUID me = UUID.randomUUID();
  private final UUID someoneElse = UUID.randomUUID();

  private static ObjectNode instrument(String name, UUID addedBy) {
    ObjectNode i = Json.obj().put("id", UUID.randomUUID().toString()).put("name", name).put("type", "stock");
    if (addedBy != null) i.put("addedBy", addedBy.toString());
    return i;
  }

  @Test
  void aUserCannotClaimAnIsinOrSymbol() {
    assertThatThrownBy(() -> service.create(me, Json.obj().put("name", "Real Co").put("isin", "INE040A01034")))
        .isInstanceOf(ValidationException.class);
    assertThatThrownBy(() -> service.create(me, Json.obj().put("name", "Real Co").put("symbol", "REAL").put("exchange", "NSE")))
        .isInstanceOf(ValidationException.class);
    verify(market, never()).insertInstrument(any());
  }

  @Test
  void aNameOnlyInstrumentIsStillAdded() {
    when(market.insertInstrument(any())).thenAnswer(i -> ((ObjectNode) i.getArgument(0)).put("id", UUID.randomUUID().toString()));
    ObjectNode added = service.create(me, Json.obj().put("name", "My unlisted fund").put("type", "mf"));
    assertThat(added.path("yours").asBoolean()).isTrue();
    assertThat(added.has("addedBy")).isFalse();
  }

  @Test
  void searchNeverShowsAnotherUsersAddition() {
    when(market.searchInstruments(anyString(), anyInt())).thenReturn(List.of(
        instrument("Acme listed", null), instrument("Acme mine", me), instrument("Acme theirs", someoneElse)));
    List<String> names = service.search(me, "Acme").stream().map(i -> i.path("name").asText()).toList();
    assertThat(names).containsExactly("Acme listed", "Acme mine");
  }

  @Test
  void anImportNeverResolvesToAnotherUsersAddition() {
    when(market.instrumentByIsin(anyString())).thenReturn(Optional.empty());
    when(market.instrumentBySymbol(anyString(), anyString())).thenReturn(Optional.empty());
    ObjectNode theirs = instrument("Acme Growth Fund", someoneElse);
    when(market.searchInstruments(anyString(), anyInt())).thenReturn(List.of(theirs));
    when(market.insertInstrument(any())).thenAnswer(i -> ((ObjectNode) i.getArgument(0)).put("id", "new"));

    ObjectNode resolved = service.resolve(null, "Acme Growth Fund", "mf", null);

    assertThat(resolved.path("id").asText()).isEqualTo("new");
  }
}
