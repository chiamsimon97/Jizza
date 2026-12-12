package com.jizza.platform.usecase.finance.orders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.finance.FinanceMarket;
import com.jizza.engine.api.finance.FinanceRecords;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.finance.ledger.EarmarkService;
import com.jizza.platform.usecase.finance.sharing.FinScopeResolver;
import com.jizza.platform.usecase.finance.sync.BrokerSyncService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** JZ-60: an order sent twice with the same key is placed once. */
class OrderIdempotencyTest {

  private final UUID me = UUID.randomUUID();
  private final FinanceRecords records = mock(FinanceRecords.class);
  private final FinanceMarket market = mock(FinanceMarket.class);
  private final BrokerSyncService brokers = mock(BrokerSyncService.class);
  private final OrderService orders = new OrderService(records, market, new FinScopeResolver(),
      mock(EarmarkService.class), brokers, mock(AuditLog.class));
  private final OrderService.OrderInput input = new OrderService.OrderInput(UUID.randomUUID(), UUID.randomUUID(),
      "buy", BigDecimal.ONE, "market", null, null);

  @Test
  void theSameKeyAgainReturnsTheFirstOrderWithoutPlacingIt() {
    UUID first = UUID.randomUUID();
    when(records.list("fin_order", me, Map.of("idempotencyKey", "key-12345678"))).thenReturn(List.of(
        Json.obj().put("id", first.toString()).put("status", "sent").put("brokerOrderId", "1512")));

    OrderService.Placed again = orders.place(me, input, "key-12345678");

    assertThat(again.orderId()).isEqualTo(first);
    assertThat(again.status()).isEqualTo("sent");
    assertThat(again.message()).contains("not placed again");
    verifyNoInteractions(brokers);
    verify(records, never()).insert(any(), any(), any());
  }

  @Test
  void aMalformedKeyIsRefused() {
    assertThatThrownBy(() -> orders.place(me, input, "bad key!")).isInstanceOf(ValidationException.class);
    verifyNoInteractions(brokers);
  }
}
