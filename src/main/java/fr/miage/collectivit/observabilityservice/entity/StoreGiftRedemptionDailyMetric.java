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
 * Strictly anonymized daily aggregate of loyalty gifts redeemed per store (SLE-62). Contains zero
 * customer PII.
 */
@Entity
@Table(
    name = "store_gift_redemption_daily_metrics",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uq_store_gift_redemption_daily",
            columnNames = {"store_uid", "metric_date", "gift_uid"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StoreGiftRedemptionDailyMetric {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "store_uid", nullable = false)
  private UUID storeUid;

  @Column(name = "metric_date", nullable = false)
  private LocalDate metricDate;

  @Column(name = "gift_uid", nullable = false)
  private UUID giftUid;

  @Column(name = "gift_name", nullable = false, length = 255)
  private String giftName;

  @Column(name = "quantity_redeemed", nullable = false)
  private long quantityRedeemed;

  @Column(name = "points_cost_total", nullable = false)
  private long pointsCostTotal;

  @Column(name = "market_value_eur", nullable = false, precision = 14, scale = 2)
  private BigDecimal marketValueEur;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;
}

