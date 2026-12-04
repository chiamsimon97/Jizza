package com.jizza.platform.usecase.cato.jobs;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.cato.CatoRecords;
import com.jizza.platform.usecase.cato.records.CatoRecordsUseCase;
import com.jizza.platform.usecase.cato.records.CatoTable;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Current pay for Kai (spec 3.3): the newest CTC on a job the user still holds. An offer is pay on
 * an application, so it never counts until the user takes the job and records it there.
 */
@Service
public class CatoPay {

  private final CatoRecordsUseCase records;
  private final CatoRecords store;

  public CatoPay(CatoRecordsUseCase records, CatoRecords store) {
    this.records = records;
    this.store = store;
  }

  public record CurrentCtc(BigDecimal amount, String currency, String employer, String effectiveFrom) {}

  @Transactional(readOnly = true)
  public Optional<CurrentCtc> currentCtc(UUID user) {
    if (!records.enabled()) return Optional.empty();
    Map<String, ObjectNode> open = store.list(CatoTable.POSITION.table, user, Map.of()).stream()
        .filter(p -> !p.hasNonNull("endMonth"))
        .collect(Collectors.toMap(p -> p.path("id").asText(), p -> p, (a, b) -> a));
    if (open.isEmpty()) return Optional.empty();
    Set<String> ids = open.keySet();
    return store.list(CatoTable.COMPENSATION.table, user, Map.of("kind", "ctc")).stream()
        .filter(c -> c.hasNonNull("positionId") && !c.hasNonNull("applicationId")
            && ids.contains(c.path("positionId").asText()))
        .max(Comparator.comparing((ObjectNode c) -> c.path("effectiveFrom").asText(""))
            .thenComparing(c -> c.path("createdAt").asText("")))
        .map(c -> new CurrentCtc(c.path("amount").decimalValue(), c.path("currency").asText("INR"),
            open.get(c.path("positionId").asText()).path("employer").asText(),
            c.path("effectiveFrom").asText(null)));
  }
}
