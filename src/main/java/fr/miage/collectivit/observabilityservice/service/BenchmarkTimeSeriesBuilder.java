package fr.miage.collectivit.observabilityservice.service;

import fr.miage.collectivit.observabilityservice.client.LoyaltyServiceClient.StoreLoyaltyRateDto;
import fr.miage.collectivit.observabilityservice.dto.BenchmarkPeriod;
import fr.miage.collectivit.observabilityservice.dto.StoreBenchmarkResponse;
import fr.miage.collectivit.observabilityservice.dto.StoreBenchmarkResponse.ChannelBreakdownItem;
import fr.miage.collectivit.observabilityservice.dto.StoreBenchmarkResponse.ComparisonSummary;
import fr.miage.collectivit.observabilityservice.dto.StoreBenchmarkResponse.LoyaltyRateSummary;
import fr.miage.collectivit.observabilityservice.dto.StoreBenchmarkResponse.MetricsSummary;
import fr.miage.collectivit.observabilityservice.dto.StoreBenchmarkResponse.SectorAverageSummary;
import fr.miage.collectivit.observabilityservice.dto.StoreBenchmarkResponse.TimeSeriesPoint;
import fr.miage.collectivit.observabilityservice.entity.StoreCatalogProjection;
import fr.miage.collectivit.observabilityservice.entity.StorePointsDailyMetric;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Pure analytical calculator assembling KPI summaries, continuous time series, channel breakdown,
 * redemption rates, and relative deltas for the anonymized sector benchmark (SLE-63 / SLE-314).
 */
@SuppressWarnings({"PMD.LawOfDemeter", "PMD.TooManyMethods", "PMD.CouplingBetweenObjects"})
final class BenchmarkTimeSeriesBuilder {

  private static final String CHANNEL_PHYSICAL = "PHYSICAL";
  private static final String CHANNEL_CLICK_AND_COLLECT = "CLICK_AND_COLLECT";
  private static final String GRANULARITY_DAY = "DAY";
  private static final String GRANULARITY_WEEK = "WEEK";
  private static final BigDecimal HUNDRED = new BigDecimal("100");
  private static final DateTimeFormatter DAY_LABEL_FMT =
      DateTimeFormatter.ofPattern("d MMM", Locale.FRENCH);
  private static final DateTimeFormatter MONTH_LABEL_FMT =
      DateTimeFormatter.ofPattern("MMM yyyy", Locale.FRENCH);
  private static final WeekFields ISO_WEEK = WeekFields.ISO;

  private BenchmarkTimeSeriesBuilder() {}

  record BenchmarkContext(
      StoreCatalogProjection targetStore,
      String comparisonScope,
      String comparisonCategory,
      List<String> availableCategories,
      BenchmarkPeriod period,
      LocalDate from,
      LocalDate to,
      Set<UUID> comparisonStoreUids,
      StoreLoyaltyRateDto storeLoyaltyRate,
      Instant lastSync) {}

  static StoreBenchmarkResponse buildAvailableResponse(
      BenchmarkContext ctx, List<StorePointsDailyMetric> metrics) {
    UUID targetUid = ctx.targetStore().getStoreUid();
    Set<UUID> comparisonUids = ctx.comparisonStoreUids();
    int sectorStoreCount = comparisonUids.size();

    Totals storeTotals = new Totals();
    Totals sectorTotals = new Totals();

    for (StorePointsDailyMetric row : metrics) {
      if (comparisonUids.contains(row.getStoreUid())) {
        sectorTotals.add(row);
      }
      if (targetUid.equals(row.getStoreUid())) {
        storeTotals.add(row);
      }
    }

    StoreLoyaltyRateDto effectiveRate = StoreLoyaltyRateDto.safeOrDefault(ctx.storeLoyaltyRate());
    LoyaltyRateSummary loyaltyRateSummary =
        new LoyaltyRateSummary(
            effectiveRate.scaledEuroAmount(), effectiveRate.scaledPointsReward());

    BigDecimal storeEarned = storeTotals.earned.setScale(1, RoundingMode.HALF_UP);
    BigDecimal storeRedeemed = storeTotals.redeemed.setScale(1, RoundingMode.HALF_UP);
    BigDecimal storeRate = computeRedemptionRate(storeRedeemed, storeEarned);
    MetricsSummary storeSummary =
        new MetricsSummary(
            storeEarned,
            storeRedeemed,
            effectiveRate.computeEuroValue(storeEarned),
            effectiveRate.computeEuroValue(storeRedeemed),
            storeRate,
            storeTotals.earnTx,
            storeTotals.redeemTx);

    BigDecimal sectorEarnedAvg = divideAverage(sectorTotals.earned, sectorStoreCount);
    BigDecimal sectorRedeemedAvg = divideAverage(sectorTotals.redeemed, sectorStoreCount);
    BigDecimal sectorRate = computeRedemptionRate(sectorTotals.redeemed, sectorTotals.earned);
    SectorAverageSummary sectorSummary =
        new SectorAverageSummary(
            sectorEarnedAvg,
            sectorRedeemedAvg,
            sectorRate,
            divideAverageLong(sectorTotals.earnTx, sectorStoreCount),
            divideAverageLong(sectorTotals.redeemTx, sectorStoreCount));

    ComparisonSummary comparison =
        new ComparisonSummary(
            computeDeltaPercent(storeEarned, sectorEarnedAvg),
            computeDeltaPercent(storeRedeemed, sectorRedeemedAvg),
            storeRate.subtract(sectorRate).setScale(1, RoundingMode.HALF_UP));

    return new StoreBenchmarkResponse(
        targetUid,
        ctx.targetStore().getCategory(),
        ctx.comparisonScope(),
        ctx.comparisonCategory(),
        ctx.availableCategories(),
        ctx.period().getCode(),
        ctx.period().getGranularity(),
        ctx.from(),
        ctx.to(),
        true,
        null,
        sectorStoreCount,
        loyaltyRateSummary,
        storeSummary,
        sectorSummary,
        comparison,
        buildChannelBreakdown(targetUid, comparisonUids, metrics),
        buildTimeSeries(ctx, metrics),
        ctx.lastSync());
  }

  private static BigDecimal divideAverage(BigDecimal total, int divisor) {
    if (total == null || divisor <= 0) {
      return BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
    }
    return total.divide(BigDecimal.valueOf(divisor), 1, RoundingMode.HALF_UP);
  }

  private static BigDecimal divideAverageLong(long total, int divisor) {
    if (divisor <= 0) {
      return BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
    }
    return BigDecimal.valueOf(total).divide(BigDecimal.valueOf(divisor), 1, RoundingMode.HALF_UP);
  }

  private static BigDecimal computeRedemptionRate(BigDecimal redeemed, BigDecimal earned) {
    if (earned == null || earned.compareTo(BigDecimal.ZERO) <= 0 || redeemed == null) {
      return BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
    }
    return redeemed.multiply(HUNDRED).divide(earned, 1, RoundingMode.HALF_UP);
  }

  private static BigDecimal computeDeltaPercent(BigDecimal storeValue, BigDecimal sectorAvg) {
    if (sectorAvg == null || sectorAvg.compareTo(BigDecimal.ZERO) <= 0) {
      return null;
    }
    return storeValue
        .subtract(sectorAvg)
        .multiply(HUNDRED)
        .divide(sectorAvg, 1, RoundingMode.HALF_UP);
  }

  private static List<ChannelBreakdownItem> buildChannelBreakdown(
      UUID targetStoreUid, Set<UUID> comparisonStoreUids, List<StorePointsDailyMetric> metrics) {
    int sectorStoreCount = comparisonStoreUids.size();
    Map<String, BucketTotals> byChannel = new LinkedHashMap<>();
    byChannel.put(CHANNEL_PHYSICAL, createBucket(CHANNEL_PHYSICAL, CHANNEL_PHYSICAL));
    byChannel.put(
        CHANNEL_CLICK_AND_COLLECT,
        createBucket(CHANNEL_CLICK_AND_COLLECT, CHANNEL_CLICK_AND_COLLECT));

    for (StorePointsDailyMetric row : metrics) {
      String channel = mapSourceToChannel(row.getSourceType());
      BucketTotals bucket = byChannel.get(channel);
      if (bucket != null) {
        bucket.add(
            row,
            targetStoreUid.equals(row.getStoreUid()),
            comparisonStoreUids.contains(row.getStoreUid()));
      }
    }

    List<ChannelBreakdownItem> items = new ArrayList<>(byChannel.size());
    for (BucketTotals bucket : byChannel.values()) {
      items.add(toChannelBreakdownItem(bucket, sectorStoreCount));
    }
    return items;
  }

  private static List<TimeSeriesPoint> buildTimeSeries(
      BenchmarkContext ctx, List<StorePointsDailyMetric> metrics) {
    UUID targetStoreUid = ctx.targetStore().getStoreUid();
    Set<UUID> comparisonStoreUids = ctx.comparisonStoreUids();
    int sectorStoreCount = comparisonStoreUids.size();
    Map<String, BucketTotals> buckets = initContinuousBuckets(ctx.period(), ctx.from(), ctx.to());

    for (StorePointsDailyMetric row : metrics) {
      String key = resolveBucketKey(ctx.period(), row.getMetricDate());
      BucketTotals bucket = buckets.get(key);
      if (bucket != null) {
        bucket.add(
            row,
            targetStoreUid.equals(row.getStoreUid()),
            comparisonStoreUids.contains(row.getStoreUid()));
      }
    }

    List<TimeSeriesPoint> points = new ArrayList<>(buckets.size());
    for (BucketTotals bucket : buckets.values()) {
      points.add(toTimeSeriesPoint(bucket, sectorStoreCount));
    }
    return points;
  }

  private static Map<String, BucketTotals> initContinuousBuckets(
      BenchmarkPeriod period, LocalDate from, LocalDate to) {
    Map<String, BucketTotals> map = new LinkedHashMap<>();
    String granularity = period.getGranularity();
    if (GRANULARITY_DAY.equals(granularity)) {
      for (LocalDate cursor = from; !cursor.isAfter(to); cursor = cursor.plusDays(1)) {
        String key = cursor.toString();
        map.put(key, createBucket(key, cursor.format(DAY_LABEL_FMT)));
      }
      return map;
    }

    if (GRANULARITY_WEEK.equals(granularity)) {
      for (LocalDate cursor = from; !cursor.isAfter(to); cursor = cursor.plusDays(1)) {
        String key = resolveWeekKey(cursor);
        if (!map.containsKey(key)) {
          int week = cursor.get(ISO_WEEK.weekOfWeekBasedYear());
          map.put(key, createBucket(key, "Sem. " + week));
        }
      }
      return map;
    }

    YearMonth startMonth = YearMonth.from(from);
    YearMonth endMonth = YearMonth.from(to);
    for (YearMonth cursor = startMonth; !cursor.isAfter(endMonth); cursor = cursor.plusMonths(1)) {
      String key = cursor.toString();
      String rawLabel = cursor.atDay(1).format(MONTH_LABEL_FMT);
      String capitalized =
          rawLabel.isEmpty()
              ? rawLabel
              : Character.toUpperCase(rawLabel.charAt(0)) + rawLabel.substring(1);
      map.put(key, createBucket(key, capitalized));
    }
    return map;
  }

  private static BucketTotals createBucket(String key, String label) {
    return new BucketTotals(key, label);
  }

  private static ChannelBreakdownItem toChannelBreakdownItem(
      BucketTotals bucket, int sectorStoreCount) {
    return new ChannelBreakdownItem(
        bucket.key,
        bucket.storeEarned.setScale(1, RoundingMode.HALF_UP),
        divideAverage(bucket.sectorEarned, sectorStoreCount),
        bucket.storeRedeemed.setScale(1, RoundingMode.HALF_UP),
        divideAverage(bucket.sectorRedeemed, sectorStoreCount));
  }

  private static TimeSeriesPoint toTimeSeriesPoint(BucketTotals bucket, int sectorStoreCount) {
    return new TimeSeriesPoint(
        bucket.key,
        bucket.label,
        bucket.storeEarned.setScale(1, RoundingMode.HALF_UP),
        divideAverage(bucket.sectorEarned, sectorStoreCount),
        bucket.storeRedeemed.setScale(1, RoundingMode.HALF_UP),
        divideAverage(bucket.sectorRedeemed, sectorStoreCount));
  }

  private static String resolveBucketKey(BenchmarkPeriod period, LocalDate date) {
    String granularity = period.getGranularity();
    if (GRANULARITY_DAY.equals(granularity)) {
      return date.toString();
    }
    if (GRANULARITY_WEEK.equals(granularity)) {
      return resolveWeekKey(date);
    }
    return YearMonth.from(date).toString();
  }

  private static String resolveWeekKey(LocalDate date) {
    int weekYear = date.get(ISO_WEEK.weekBasedYear());
    int weekNum = date.get(ISO_WEEK.weekOfWeekBasedYear());
    return String.format(Locale.ROOT, "%04d-W%02d", weekYear, weekNum);
  }

  private static String mapSourceToChannel(String sourceType) {
    if (sourceType == null) {
      return CHANNEL_PHYSICAL;
    }
    String upper = sourceType.toUpperCase(Locale.ROOT);
    if (upper.contains("CLICK") || upper.contains("ORDER")) {
      return CHANNEL_CLICK_AND_COLLECT;
    }
    return CHANNEL_PHYSICAL;
  }

  private static final class Totals {
    private BigDecimal earned = BigDecimal.ZERO;
    private BigDecimal redeemed = BigDecimal.ZERO;
    private long earnTx;
    private long redeemTx;

    private void add(StorePointsDailyMetric row) {
      if (row.getPointsEarned() != null) {
        this.earned = this.earned.add(row.getPointsEarned());
      }
      if (row.getPointsRedeemed() != null) {
        this.redeemed = this.redeemed.add(row.getPointsRedeemed());
      }
      this.earnTx += row.getEarnTxCount();
      this.redeemTx += row.getRedeemTxCount();
    }
  }

  private static final class BucketTotals {
    private final String key;
    private final String label;
    private BigDecimal storeEarned = BigDecimal.ZERO;
    private BigDecimal storeRedeemed = BigDecimal.ZERO;
    private BigDecimal sectorEarned = BigDecimal.ZERO;
    private BigDecimal sectorRedeemed = BigDecimal.ZERO;

    private BucketTotals(String key, String label) {
      this.key = key;
      this.label = label;
    }

    private void add(
        StorePointsDailyMetric row, boolean isTargetStore, boolean isInComparisonPool) {
      BigDecimal earned = row.getPointsEarned() != null ? row.getPointsEarned() : BigDecimal.ZERO;
      BigDecimal redeemed =
          row.getPointsRedeemed() != null ? row.getPointsRedeemed() : BigDecimal.ZERO;
      if (isInComparisonPool) {
        this.sectorEarned = this.sectorEarned.add(earned);
        this.sectorRedeemed = this.sectorRedeemed.add(redeemed);
      }
      if (isTargetStore) {
        this.storeEarned = this.storeEarned.add(earned);
        this.storeRedeemed = this.storeRedeemed.add(redeemed);
      }
    }
  }
}
