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
 * Strictly anonymized daily revenue & attendance aggregate segmented by VFP status (VFP / STANDARD)
 * and channel (SLE-64). Contains zero customer PII.
 */
@Entity
@Table(
    name = "store_vfp_segment_daily_metrics",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uq_store_vfp_segment_daily",
            columnNames = {"store_uid", "metric_date", "vfp_status", "channel"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StoreVfpSegmentDailyMetric {

  public static final String STATUS_VFP = "VFP";
  public static final String STATUS_STANDARD = "STANDARD";

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "store_uid", nullable = false)
  private UUID storeUid;

  @Column(name = "metric_date", nullable = false)
  private LocalDate metricDate;

  @Column(name = "vfp_status", nullable = false, length = 16)
  private String vfpStatus;

  @Column(name = "channel", nullable = false, length = 32)
  private String channel;

  @Column(name = "revenue_eur", nullable = false, precision = 14, scale = 2)
  private BigDecimal revenueEur;

  @Column(name = "tx_count", nullable = false)
  private long txCount;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;
}

