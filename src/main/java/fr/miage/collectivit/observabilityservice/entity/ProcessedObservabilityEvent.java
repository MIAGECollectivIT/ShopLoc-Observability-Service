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

/** Idempotency log for consumed Kafka events across Sales and Loyalty topics (SLE-62). */
@Entity
@Table(name = "processed_observability_events")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ProcessedObservabilityEvent {

  @Id
  @Column(name = "event_key", length = 160)
  private String eventKey;

  @Column(name = "event_type", nullable = false, length = 40)
  private String eventType;

  @Column(name = "processed_at", nullable = false)
  private Instant processedAt;
}

