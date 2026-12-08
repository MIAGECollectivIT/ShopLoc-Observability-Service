package fr.miage.collectivit.observabilityservice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Strictly anonymized daily revenue aggregate per store and channel (Click & Collect / Physical)
 * (SLE-62). Contains zero customer PII.
 */
@Entity
@Table(
    name = "store_revenue_daily_metrics",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uq_store_revenue_daily",
            columnNames = {"store_uid", "metric_date", "channel"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StoreRevenueDailyMetric {

  public static final String CHANNEL_CLICK_AND_COLLECT = "CLICK_AND_COLLECT";
  public static final String CHANNEL_PHYSICAL = "PHYSICAL";

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "store_uid", nullable = false)
  private UUID storeUid;

  @Column(name = "metric_date", nullable = false)
  private LocalDate metricDate;

  @Column(name = "channel", nullable = false, length = 32)
  private String channel;

  @Column(name = "revenue_eur", nullable = false, precision = 14, scale = 2)
  private BigDecimal revenueEur;

  @Column(name = "tx_count", nullable = false)
  private long txCount;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;
}

