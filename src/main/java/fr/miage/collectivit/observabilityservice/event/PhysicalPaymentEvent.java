package fr.miage.collectivit.observabilityservice.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Anonymized physical in-store payment event consumed from Sales Service (SLE-62). Customer PII
 * fields are intentionally ignored.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PhysicalPaymentEvent(
    String transactionReference, UUID storeUid, BigDecimal amount, Instant timestamp) {}

