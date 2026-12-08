package fr.miage.collectivit.observabilityservice.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Anonymized gift redemption event consumed from Loyalty Service (SLE-62). Contains zero customer
 * PII.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GiftRedeemedEvent(
    String transactionReference,
    UUID storeUid,
    UUID giftUid,
    String giftName,
    int quantity,
    int unitPointsCost,
    int totalPointsCost,
    BigDecimal unitMarketValueEur,
    BigDecimal totalMarketValueEur,
    String sourceType,
    Instant occurredAt) {}

