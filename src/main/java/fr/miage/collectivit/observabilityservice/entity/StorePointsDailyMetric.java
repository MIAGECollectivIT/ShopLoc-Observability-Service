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
 * Strictly anonymized daily aggregate of loyalty points earned and redeemed per store and channel
 * (SLE-63 / SLE-312). Contains zero customer PII.
 */
@Entity
@Table(
    name = "store_points_daily_metrics",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uq_store_points_daily",
            columnNames = {"store_uid", "metric_date", "source_type"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StorePointsDailyMetric {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "store_uid", nullable = false)
  private UUID storeUid;

  @Column(name = "metric_date", nullable = false)
  private LocalDate metricDate;

  @Column(name = "source_type", nullable = false, length = 40)
  private String sourceType;

  @Column(name = "points_earned", nullable = false, precision = 14, scale = 1)
  private BigDecimal pointsEarned;

  @Column(name = "points_redeemed", nullable = false, precision = 14, scale = 1)
  private BigDecimal pointsRedeemed;

  @Column(name = "earn_tx_count", nullable = false)
  private long earnTxCount;

  @Column(name = "redeem_tx_count", nullable = false)
  private long redeemTxCount;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;
}
