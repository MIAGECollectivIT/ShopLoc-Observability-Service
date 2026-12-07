package fr.miage.collectivit.observabilityservice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Idempotency registry for consumed Kafka loyalty movement events (SLE-63 / SLE-312). */
@Entity
@Table(name = "processed_loyalty_events")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ProcessedLoyaltyEvent {

  @Id
  @Column(name = "transaction_reference", nullable = false, length = 128)
  private String transactionReference;

  @Column(name = "processed_at", nullable = false)
  private Instant processedAt;
}
