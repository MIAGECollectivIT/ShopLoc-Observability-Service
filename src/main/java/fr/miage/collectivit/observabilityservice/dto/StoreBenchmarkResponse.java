package fr.miage.collectivit.observabilityservice.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Strictly anonymized merchant sector benchmark payload (SLE-63 / SLE-314). Exposes only the
 * requesting store's own metrics and anonymized sector averages — zero peer names, zero peer UIDs,
 * and zero customer personal data.
 */
public record StoreBenchmarkResponse(
    UUID storeUid,
    String category,
    String comparisonScope,
    String comparisonCategory,
    List<String> availableCategories,
    String period,
    String granularity,
    LocalDate from,
    LocalDate to,
    boolean available,
    String unavailableReason,
    int sectorStoreCount,
    LoyaltyRateSummary loyaltyRate,
    MetricsSummary storeMetrics,
    SectorAverageSummary sectorAverage,
    ComparisonSummary comparison,
    List<ChannelBreakdownItem> channelBreakdown,
    List<TimeSeriesPoint> timeSeries,
    Instant lastSyncedAt) {

  public record LoyaltyRateSummary(BigDecimal euroAmount, BigDecimal pointsReward) {}

  public record MetricsSummary(
      BigDecimal pointsEarned,
      BigDecimal pointsRedeemed,
      BigDecimal pointsEarnedEuroValue,
      BigDecimal pointsRedeemedEuroValue,
      BigDecimal redemptionRatePercent,
      long earnTransactionCount,
      long redeemTransactionCount) {}

  public record SectorAverageSummary(
      BigDecimal pointsEarned,
      BigDecimal pointsRedeemed,
      BigDecimal redemptionRatePercent,
      BigDecimal earnTransactionCount,
      BigDecimal redeemTransactionCount) {}

  public record ComparisonSummary(
      BigDecimal pointsEarnedDeltaPercent,
      BigDecimal pointsRedeemedDeltaPercent,
      BigDecimal redemptionRateDeltaPoints) {}

  public record ChannelBreakdownItem(
      String channel,
      BigDecimal storePointsEarned,
      BigDecimal sectorAvgPointsEarned,
      BigDecimal storePointsRedeemed,
      BigDecimal sectorAvgPointsRedeemed) {}

  public record TimeSeriesPoint(
      String bucket,
      String label,
      BigDecimal storePointsEarned,
      BigDecimal sectorAvgPointsEarned,
      BigDecimal storePointsRedeemed,
      BigDecimal sectorAvgPointsRedeemed) {}
}
