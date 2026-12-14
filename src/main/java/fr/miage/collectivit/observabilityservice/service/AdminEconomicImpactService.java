package fr.miage.collectivit.observabilityservice.service;

import fr.miage.collectivit.observabilityservice.dto.AdminEconomicImpactResponse;
import fr.miage.collectivit.observabilityservice.dto.AdminEconomicImpactResponse.AttendanceMatrixRow;
import fr.miage.collectivit.observabilityservice.dto.AdminEconomicImpactResponse.MobilityVsRevenuePoint;
import fr.miage.collectivit.observabilityservice.dto.AdminEconomicImpactResponse.Summary;
import fr.miage.collectivit.observabilityservice.dto.AdminEconomicImpactResponse.VfpDynamics;
import fr.miage.collectivit.observabilityservice.dto.AdminEconomicImpactResponse.VfpDynamicsPoint;
import fr.miage.collectivit.observabilityservice.entity.MobilityBenefitDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StoreCatalogProjection;
import fr.miage.collectivit.observabilityservice.entity.StoreGiftRedemptionDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StoreRevenueDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StoreVfpSegmentDailyMetric;
import fr.miage.collectivit.observabilityservice.repository.MobilityBenefitDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreGiftRedemptionDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreRevenueDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreVfpSegmentDailyMetricRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Computes strictly anonymized territorial economic impact analytics (SLE-64). */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.LawOfDemeter", "PMD.CouplingBetweenObjects", "PMD.ExcessiveImports"})
public class AdminEconomicImpactService {

  private static final BigDecimal HUNDRED = new BigDecimal("100");

  private final AdminAnalyticsHelper helper;
  private final StoreRevenueDailyMetricRepository revenueRepository;
  private final StoreGiftRedemptionDailyMetricRepository giftRepository;
  private final MobilityBenefitDailyMetricRepository mobilityRepository;
  private final StoreVfpSegmentDailyMetricRepository vfpSegmentRepository;

  @Transactional(readOnly = true)
  public AdminEconomicImpactResponse getEconomicImpact(
      LocalDate from, LocalDate to, String category, String vfpStatus) {
    String normalizedCategory = helper.normalizeCategoryFilter(category);
    String normalizedVfp = normalizeVfpFilter(vfpStatus);

    Map<UUID, StoreCatalogProjection> storeMap = helper.loadStoreMap();
    Set<UUID> matchingStoreUids = helper.filterStoreUids(storeMap, normalizedCategory);

    List<StoreVfpSegmentDailyMetric> vfpRows =
        vfpSegmentRepository.findByMetricDateBetween(from, to).stream()
            .filter(
                r ->
                    helper.matchesStoreFilter(
                        r.getStoreUid(), matchingStoreUids, normalizedCategory))
            .toList();

    List<StoreRevenueDailyMetric> fallbackRevenueRows =
        vfpRows.isEmpty()
            ? revenueRepository.findByMetricDateBetween(from, to).stream()
                .filter(
                    r ->
                        helper.matchesStoreFilter(
                            r.getStoreUid(), matchingStoreUids, normalizedCategory))
                .toList()
            : List.of();

    VfpDynamics vfpDynamics = buildVfpDynamics(vfpRows, fallbackRevenueRows);
    RevenueAggregation revAgg =
        aggregateRevenue(vfpRows, fallbackRevenueRows, normalizedVfp, storeMap);
    MobilityAggregation mobAgg =
        aggregateMobility(mobilityRepository.findByMetricDateBetween(from, to));

    BigDecimal partnerCost =
        giftRepository.findByMetricDateBetween(from, to).stream()
            .filter(
                r ->
                    helper.matchesStoreFilter(
                        r.getStoreUid(), matchingStoreUids, normalizedCategory))
            .map(StoreGiftRedemptionDailyMetric::getMarketValueEur)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

    Summary summary = buildSummary(revAgg, mobAgg, partnerCost);
    List<MobilityVsRevenuePoint> series =
        buildMobilityVsRevenueSeries(revAgg.revenueByDate, mobAgg.byDate);
    List<AttendanceMatrixRow> attendanceMatrix = buildAttendanceMatrix(revAgg.attendanceByCategory);

    return new AdminEconomicImpactResponse(
        from,
        to,
        normalizedCategory,
        normalizedVfp,
        helper.extractCategories(storeMap),
        summary,
        series,
        vfpDynamics,
        attendanceMatrix);
  }

  private RevenueAggregation aggregateRevenue(
      List<StoreVfpSegmentDailyMetric> vfpRows,
      List<StoreRevenueDailyMetric> fallbackRevenueRows,
      String normalizedVfp,
      Map<UUID, StoreCatalogProjection> storeMap) {
    RevenueAggregation agg = new RevenueAggregation();
    if (!vfpRows.isEmpty()) {
      for (StoreVfpSegmentDailyMetric row : vfpRows) {
        if (AdminAnalyticsHelper.FILTER_ALL.equals(normalizedVfp)
            || normalizedVfp.equalsIgnoreCase(row.getVfpStatus())) {
          agg.record(
              row.getMetricDate(),
              row.getChannel(),
              row.getTxCount(),
              row.getRevenueEur(),
              helper.resolveStoreCategory(storeMap, row.getStoreUid()));
        }
      }
      return agg;
    }

    if (StoreVfpSegmentDailyMetric.STATUS_VFP.equals(normalizedVfp)) {
      return agg;
    }

    for (StoreRevenueDailyMetric row : fallbackRevenueRows) {
      agg.record(
          row.getMetricDate(),
          row.getChannel(),
          row.getTxCount(),
          row.getRevenueEur(),
          helper.resolveStoreCategory(storeMap, row.getStoreUid()));
    }
    return agg;
  }

  private MobilityAggregation aggregateMobility(List<MobilityBenefitDailyMetric> rows) {
    MobilityAggregation agg = new MobilityAggregation();
    for (MobilityBenefitDailyMetric row : rows) {
      agg.record(row);
    }
    return agg;
  }

  private Summary buildSummary(
      RevenueAggregation revAgg, MobilityAggregation mobAgg, BigDecimal partnerCost) {
    BigDecimal totalRevenue = revAgg.totalRevenue;
    long totalTx = revAgg.totalTx;
    BigDecimal mobilityCost = mobAgg.parkingCost.add(mobAgg.transitCost);

    BigDecimal averageBasket =
        totalTx > 0
            ? totalRevenue.divide(BigDecimal.valueOf(totalTx), 2, RoundingMode.HALF_UP)
            : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    BigDecimal roiPercent = BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
    BigDecimal roiMultiplier = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    if (mobilityCost.compareTo(BigDecimal.ZERO) > 0) {
      roiPercent =
          totalRevenue
              .subtract(mobilityCost)
              .multiply(HUNDRED)
              .divide(mobilityCost, 1, RoundingMode.HALF_UP);
      roiMultiplier = totalRevenue.divide(mobilityCost, 2, RoundingMode.HALF_UP);
    }

    return new Summary(
        totalRevenue.setScale(2, RoundingMode.HALF_UP),
        totalTx,
        averageBasket,
        mobilityCost.setScale(2, RoundingMode.HALF_UP),
        mobAgg.parkingCount,
        mobAgg.parkingCost.setScale(2, RoundingMode.HALF_UP),
        mobAgg.transitCount,
        mobAgg.transitCost.setScale(2, RoundingMode.HALF_UP),
        roiPercent,
        roiMultiplier,
        partnerCost.setScale(2, RoundingMode.HALF_UP));
  }

  private List<MobilityVsRevenuePoint> buildMobilityVsRevenueSeries(
      Map<LocalDate, BigDecimal> revenueByDate, Map<LocalDate, MutableMobility> mobilityByDate) {
    Set<LocalDate> mergedDates = new HashSet<>(revenueByDate.keySet());
    mergedDates.addAll(mobilityByDate.keySet());
    List<LocalDate> sortedDates = mergedDates.stream().sorted().toList();

    List<MobilityVsRevenuePoint> series = new ArrayList<>(sortedDates.size());
    MutableMobility emptyMobility = new MutableMobility();
    for (LocalDate d : sortedDates) {
      BigDecimal rev = revenueByDate.getOrDefault(d, BigDecimal.ZERO);
      MutableMobility mob = mobilityByDate.getOrDefault(d, emptyMobility);
      series.add(createMobilityPoint(d, rev, mob));
    }
    return series;
  }

  private MobilityVsRevenuePoint createMobilityPoint(
      LocalDate date, BigDecimal rev, MutableMobility mob) {
    return new MobilityVsRevenuePoint(
        date,
        rev.setScale(2, RoundingMode.HALF_UP),
        mob.totalCost.setScale(2, RoundingMode.HALF_UP),
        mob.parkingCount,
        mob.transitCount);
  }

  private List<AttendanceMatrixRow> buildAttendanceMatrix(
      Map<String, MutableAttendance> attendanceByCategory) {
    return attendanceByCategory.entrySet().stream()
        .map(
            e -> {
              MutableAttendance a = e.getValue();
              return new AttendanceMatrixRow(
                  e.getKey(),
                  a.ccTx,
                  a.ccRevenue.setScale(2, RoundingMode.HALF_UP),
                  a.physTx,
                  a.physRevenue.setScale(2, RoundingMode.HALF_UP),
                  a.ccTx + a.physTx,
                  a.ccRevenue.add(a.physRevenue).setScale(2, RoundingMode.HALF_UP));
            })
        .sorted(Comparator.comparing(AttendanceMatrixRow::totalRevenueEur).reversed())
        .toList();
  }

  private VfpDynamics buildVfpDynamics(
      List<StoreVfpSegmentDailyMetric> vfpRows, List<StoreRevenueDailyMetric> fallbackRevenueRows) {
    BigDecimal vfpRev = BigDecimal.ZERO;
    long vfpTx = 0L;
    BigDecimal stdRev = BigDecimal.ZERO;
    long stdTx = 0L;
    Map<LocalDate, MutableVfpPoint> byDate = new TreeMap<>();

    if (!vfpRows.isEmpty()) {
      for (StoreVfpSegmentDailyMetric row : vfpRows) {
        MutableVfpPoint p =
            byDate.computeIfAbsent(row.getMetricDate(), ignored -> createVfpPoint());
        if (StoreVfpSegmentDailyMetric.STATUS_VFP.equalsIgnoreCase(row.getVfpStatus())) {
          vfpRev = vfpRev.add(row.getRevenueEur());
          vfpTx += row.getTxCount();
          p.addVfp(row.getRevenueEur(), row.getTxCount());
        } else {
          stdRev = stdRev.add(row.getRevenueEur());
          stdTx += row.getTxCount();
          p.addStandard(row.getRevenueEur(), row.getTxCount());
        }
      }
    } else {
      for (StoreRevenueDailyMetric row : fallbackRevenueRows) {
        MutableVfpPoint p =
            byDate.computeIfAbsent(row.getMetricDate(), ignored -> createVfpPoint());
        stdRev = stdRev.add(row.getRevenueEur());
        stdTx += row.getTxCount();
        p.addStandard(row.getRevenueEur(), row.getTxCount());
      }
    }

    BigDecimal total = vfpRev.add(stdRev);
    List<VfpDynamicsPoint> series =
        byDate.entrySet().stream()
            .map(
                e ->
                    new VfpDynamicsPoint(
                        e.getKey(),
                        e.getValue().vfpRevenue.setScale(2, RoundingMode.HALF_UP),
                        e.getValue().stdRevenue.setScale(2, RoundingMode.HALF_UP),
                        e.getValue().vfpTx,
                        e.getValue().stdTx))
            .toList();

    return new VfpDynamics(
        vfpRev.setScale(2, RoundingMode.HALF_UP),
        vfpTx,
        helper.computePercent(vfpRev, total),
        stdRev.setScale(2, RoundingMode.HALF_UP),
        stdTx,
        helper.computePercent(stdRev, total),
        series);
  }

  private MutableVfpPoint createVfpPoint() {
    return new MutableVfpPoint();
  }

  private String normalizeVfpFilter(String vfpStatus) {
    if (vfpStatus == null
        || vfpStatus.isBlank()
        || AdminAnalyticsHelper.FILTER_ALL.equalsIgnoreCase(vfpStatus.trim())) {
      return AdminAnalyticsHelper.FILTER_ALL;
    }
    String upper = vfpStatus.trim().toUpperCase(Locale.ROOT);
    if (StoreVfpSegmentDailyMetric.STATUS_VFP.equals(upper)
        || StoreVfpSegmentDailyMetric.STATUS_STANDARD.equals(upper)) {
      return upper;
    }
    return AdminAnalyticsHelper.FILTER_ALL;
  }

  private static final class RevenueAggregation {
    BigDecimal totalRevenue = BigDecimal.ZERO;
    long totalTx;
    final Map<LocalDate, BigDecimal> revenueByDate = new TreeMap<>();
    final Map<String, MutableAttendance> attendanceByCategory = new LinkedHashMap<>();

    void record(LocalDate date, String channel, long txCount, BigDecimal revenue, String category) {
      totalRevenue = totalRevenue.add(revenue);
      totalTx += txCount;
      revenueByDate.merge(date, revenue, BigDecimal::add);
      attendanceByCategory
          .computeIfAbsent(category, ignored -> createAttendance())
          .add(channel, txCount, revenue);
    }

    private static MutableAttendance createAttendance() {
      return new MutableAttendance();
    }
  }

  private static final class MobilityAggregation {
    long parkingCount;
    BigDecimal parkingCost = BigDecimal.ZERO;
    long transitCount;
    BigDecimal transitCost = BigDecimal.ZERO;
    final Map<LocalDate, MutableMobility> byDate = new TreeMap<>();

    void record(MobilityBenefitDailyMetric row) {
      MutableMobility m = byDate.computeIfAbsent(row.getMetricDate(), ignored -> createMobility());
      if (MobilityBenefitDailyMetric.TYPE_PARKING.equalsIgnoreCase(row.getBenefitType())) {
        parkingCount += row.getUsageCount();
        parkingCost = parkingCost.add(row.getTotalCostEur());
        m.parkingCount += row.getUsageCount();
        m.totalCost = m.totalCost.add(row.getTotalCostEur());
      } else if (MobilityBenefitDailyMetric.TYPE_TRANSIT.equalsIgnoreCase(row.getBenefitType())) {
        transitCount += row.getUsageCount();
        transitCost = transitCost.add(row.getTotalCostEur());
        m.transitCount += row.getUsageCount();
        m.totalCost = m.totalCost.add(row.getTotalCostEur());
      }
    }

    private static MutableMobility createMobility() {
      return new MutableMobility();
    }
  }

  private static final class MutableMobility {
    long parkingCount;
    long transitCount;
    BigDecimal totalCost = BigDecimal.ZERO;
  }

  private static final class MutableVfpPoint {
    BigDecimal vfpRevenue = BigDecimal.ZERO;
    BigDecimal stdRevenue = BigDecimal.ZERO;
    long vfpTx;
    long stdTx;

    void addVfp(BigDecimal rev, long tx) {
      vfpRevenue = vfpRevenue.add(rev);
      vfpTx += tx;
    }

    void addStandard(BigDecimal rev, long tx) {
      stdRevenue = stdRevenue.add(rev);
      stdTx += tx;
    }
  }

  private static final class MutableAttendance {
    long ccTx;
    BigDecimal ccRevenue = BigDecimal.ZERO;
    long physTx;
    BigDecimal physRevenue = BigDecimal.ZERO;

    void add(String channel, long tx, BigDecimal revenue) {
      if (StoreRevenueDailyMetric.CHANNEL_CLICK_AND_COLLECT.equalsIgnoreCase(channel)) {
        this.ccTx += tx;
        this.ccRevenue = this.ccRevenue.add(revenue);
      } else {
        this.physTx += tx;
        this.physRevenue = this.physRevenue.add(revenue);
      }
    }
  }
}
