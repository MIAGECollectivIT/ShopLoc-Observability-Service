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
 * Strictly anonymized daily aggregate of top-selling products per store (SLE-65). Contains zero
 * customer PII.
 */
@Entity
@Table(
    name = "store_product_daily_metrics",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uq_store_product_daily",
            columnNames = {"store_uid", "metric_date", "product_name"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StoreProductDailyMetric {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "store_uid", nullable = false)
  private UUID storeUid;

  @Column(name = "metric_date", nullable = false)
  private LocalDate metricDate;

  @Column(name = "product_uid")
  private UUID productUid;

  @Column(name = "product_name", nullable = false, length = 255)
  private String productName;

  @Column(name = "quantity_sold", nullable = false)
  private long quantitySold;

  @Column(name = "revenue_eur", nullable = false, precision = 14, scale = 2)
  private BigDecimal revenueEur;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;
}

