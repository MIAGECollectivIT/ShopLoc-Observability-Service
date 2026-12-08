package fr.miage.collectivit.observabilityservice.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Anonymized Click & Collect order paid event consumed from Sales Service (SLE-62). Customer PII
 * fields are intentionally ignored.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record OrderPaidEvent(
    String orderReference,
    BigDecimal totalAmount,
    List<StoreBreakdown> stores,
    Instant timestamp) {

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record StoreBreakdown(UUID storeUid, String storeName, BigDecimal amount) {}
}

