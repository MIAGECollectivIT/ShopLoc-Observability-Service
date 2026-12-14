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
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Strictly anonymized daily aggregate of VFP mobility benefits (parking & transit) funded by the
 * municipality (SLE-64). Contains zero customer PII.
 */
@Entity
@Table(
    name = "mobility_benefit_daily_metrics",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uq_mobility_benefit_daily",
            columnNames = {"metric_date", "benefit_type"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MobilityBenefitDailyMetric {

  public static final String TYPE_PARKING = "PARKING";
  public static final String TYPE_TRANSIT = "TRANSIT";

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "metric_date", nullable = false)
  private LocalDate metricDate;

  @Column(name = "benefit_type", nullable = false, length = 32)
  private String benefitType;

  @Column(name = "usage_count", nullable = false)
  private long usageCount;

  @Column(name = "unit_cost_eur", nullable = false, precision = 10, scale = 2)
  private BigDecimal unitCostEur;

  @Column(name = "total_cost_eur", nullable = false, precision = 14, scale = 2)
  private BigDecimal totalCostEur;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;
}

