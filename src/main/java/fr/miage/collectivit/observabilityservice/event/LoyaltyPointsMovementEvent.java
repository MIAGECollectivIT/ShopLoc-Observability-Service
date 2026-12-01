package fr.miage.collectivit.observabilityservice.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Strictly anonymized Kafka event consumed from Loyalty Service whenever points are earned or
 * redeemed for a store (SLE-63 / SLE-312). Contains zero customer PII.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LoyaltyPointsMovementEvent(
    String transactionReference,
    UUID storeUid,
    String movementType,
    BigDecimal points,
    String sourceType,
    Instant occurredAt) {}
