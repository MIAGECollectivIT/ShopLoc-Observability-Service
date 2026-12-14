package fr.miage.collectivit.observabilityservice.service;

import fr.miage.collectivit.observabilityservice.dto.AdminDecisionSupportResponse;
import fr.miage.collectivit.observabilityservice.dto.AdminDecisionSupportResponse.ChannelEvolutionPoint;
import fr.miage.collectivit.observabilityservice.dto.AdminDecisionSupportResponse.ChannelSummary;
import fr.miage.collectivit.observabilityservice.dto.AdminDecisionSupportResponse.TopGiftItem;
import fr.miage.collectivit.observabilityservice.dto.AdminDecisionSupportResponse.TopMerchantItem;
import fr.miage.collectivit.observabilityservice.dto.AdminDecisionSupportResponse.TopProductItem;
import fr.miage.collectivit.observabilityservice.dto.AdminEconomicImpactResponse;
import fr.miage.collectivit.observabilityservice.dto.AdminEconomicImpactResponse.AttendanceMatrixRow;
import fr.miage.collectivit.observabilityservice.dto.AdminEconomicImpactResponse.MobilityVsRevenuePoint;
import fr.miage.collectivit.observabilityservice.dto.AdminEconomicImpactResponse.Summary;
import fr.miage.collectivit.observabilityservice.dto.AdminEconomicImpactResponse.VfpDynamics;
import fr.miage.collectivit.observabilityservice.dto.AdminEconomicImpactResponse.VfpDynamicsPoint;
import fr.miage.collectivit.observabilityservice.entity.MobilityBenefitDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StoreCatalogProjection;
import fr.miage.collectivit.observabilityservice.entity.StoreGiftRedemptionDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StorePointsDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StoreProductDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StoreRevenueDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StoreVfpSegmentDailyMetric;
import fr.miage.collectivit.observabilityservice.repository.MobilityBenefitDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreCatalogProjectionRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreGiftRedemptionDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StorePointsDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreProductDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreRevenueDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreVfpSegmentDailyMetricRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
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

/**
 * Computes strictly anonymized territorial analytics for the Admin Economic Impact (SLE-64) and
 * Decision Support (SLE-65) dashboards.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.LawOfDemeter", "PMD.ExcessiveImports", "PMD.TooManyMethods"})
public class AdminAnalyticsService {

  private static final String FILTER_ALL = "ALL";
  private static final String DEFAULT_CATEGORY = "Autre";
  private static final BigDecimal HUNDRED = new BigDecimal("100");
  private static final int TOP_LIMIT = 10;

  private final StoreCatalogProjectionRepository storeCatalogRepository;
  private final StoreRevenueDailyMetricRepository revenueRepository;
  private final StoreGiftRedemptionDailyMetricRepository giftRepository;
  private final StorePointsDailyMetricRepository pointsRepository;
  private final MobilityBenefitDailyMetricRepository mobilityRepository;
  private final StoreVfpSegmentDailyMetricRepository vfpSegmentRepository;
  private final StoreProductDailyMetricRepository productRepository;

  @Transactional(readOnly = true)
  public AdminEconomicImpactResponse getEconomicImpact(
      LocalDate from, LocalDate to, String category, String vfpStatus) {
    String normalizedCategory = normalizeCategoryFilter(category);
    String normalizedVfp = normalizeVfpFilter(vfpStatus);

    Map<UUID, StoreCatalogProjection> storeMap = loadStoreMap();
    List<String> availableCategories = extractCategories(storeMap);
    Set<UUID> matchingStoreUids = filterStoreUids(storeMap, normalizedCategory);

    List<StoreVfpSegmentDailyMetric> vfpRows =
        vfpSegmentRepository.findByMetricDateBetween(from, to).stream()
            .filter(r -> matchesStoreFilter(r.getStoreUid(), matchingStoreUids, normalizedCategory))
            .toList();

    List<StoreRevenueDailyMetric> fallbackRevenueRows =
        vfpRows.isEmpty()
            ? revenueRepository.findByMetricDateBetween(from, to).stream()
                .filter(
                    r -> matchesStoreFilter(r.getStoreUid(), matchingStoreUids, normalizedCategory))
                .toList()
            : List.of();

    List<MobilityBenefitDailyMetric> mobilityRows =
        mobilityRepository.findByMetricDateBetween(from, to);
    List<StoreGiftRedemptionDailyMetric> giftRows =
        giftRepository.findByMetricDateBetween(from, to).stream()
            .filter(r -> matchesStoreFilter(r.getStoreUid(), matchingStoreUids, normalizedCategory))
            .toList();

    VfpDynamics vfpDynamics = buildVfpDynamics(vfpRows, fallbackRevenueRows);

    List<StoreVfpSegmentDailyMetric> filteredVfpRows =
        FILTER_ALL.equals(normalizedVfp)
            ? vfpRows
            : vfpRows.stream()
                .filter(r -> normalizedVfp.equalsIgnoreCase(r.getVfpStatus()))
                .toList();

    BigDecimal totalRevenue = BigDecimal.ZERO;
    long totalTx = 0L;
    Map<LocalDate, BigDecimal> revenueByDate = new TreeMap<>();
    Map<String, MutableAttendance> attendanceByCategory = new LinkedHashMap<>();

    if (!vfpRows.isEmpty()) {
      for (StoreVfpSegmentDailyMetric row : filteredVfpRows) {
        totalRevenue = totalRevenue.add(row.getRevenueEur());
        totalTx += row.getTxCount();
        revenueByDate.merge(row.getMetricDate(), row.getRevenueEur(), BigDecimal::add);
        String cat = resolveStoreCategory(storeMap, row.getStoreUid());
        MutableAttendance att =
            attendanceByCategory.computeIfAbsent(cat, ignored -> new MutableAttendance());
        att.add(row.getChannel(), row.getTxCount(), row.getRevenueEur());
      }
    } else if (!FILTER_ALL.equals(normalizedVfp) && StoreVfpSegmentDailyMetric.STATUS_VFP.equals(normalizedVfp)) {
      // No VFP-specific fallback data when filtering strictly on VFP
    } else {
      for (StoreRevenueDailyMetric row : fallbackRevenueRows) {
        totalRevenue = totalRevenue.add(row.getRevenueEur());
        totalTx += row.getTxCount();
        revenueByDate.merge(row.getMetricDate(), row.getRevenueEur(), BigDecimal::add);
        String cat = resolveStoreCategory(storeMap, row.getStoreUid());
        MutableAttendance att =
            attendanceByCategory.computeIfAbsent(cat, ignored -> new MutableAttendance());
        att.add(row.getChannel(), row.getTxCount(), row.getRevenueEur());
      }
    }

    long parkingCount = 0L;
    BigDecimal parkingCost = BigDecimal.ZERO;
    long transitCount = 0L;
    BigDecimal transitCost = BigDecimal.ZERO;
    Map<LocalDate, MutableMobility> mobilityByDate = new TreeMap<>();

    for (MobilityBenefitDailyMetric row : mobilityRows) {
      MutableMobility m =
          mobilityByDate.computeIfAbsent(row.getMetricDate(), ignored -> new MutableMobility());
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

    BigDecimal mobilityCost = parkingCost.add(transitCost);
    BigDecimal partnerCost =
        giftRows.stream()
            .map(StoreGiftRedemptionDailyMetric::getMarketValueEur)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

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

    Set<LocalDate> allDates = new TreeMap<LocalDate, Boolean>().keySet();
    Set<LocalDate> mergedDates = new HashSet<>(revenueByDate.keySet());
    mergedDates.addAll(mobilityByDate.keySet());
    List<LocalDate> sortedDates = mergedDates.stream().sorted().toList();

    List<MobilityVsRevenuePoint> series = new ArrayList<>(sortedDates.size());
    for (LocalDate d : sortedDates) {
      BigDecimal rev = revenueByDate.getOrDefault(d, BigDecimal.ZERO);
      MutableMobility mob = mobilityByDate.getOrDefault(d, new MutableMobility());
      series.add(
          new MobilityVsRevenuePoint(
              d,
              rev.setScale(2, RoundingMode.HALF_UP),
              mob.totalCost.setScale(2, RoundingMode.HALF_UP),
              mob.parkingCount,
              mob.transitCount));
    }

    List<AttendanceMatrixRow> attendanceMatrix =
        attendanceByCategory.entrySet().stream()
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

    Summary summary =
        new Summary(
            totalRevenue.setScale(2, RoundingMode.HALF_UP),
            totalTx,
            averageBasket,
            mobilityCost.setScale(2, RoundingMode.HALF_UP),
            parkingCount,
            parkingCost.setScale(2, RoundingMode.HALF_UP),
            transitCount,
            transitCost.setScale(2, RoundingMode.HALF_UP),
            roiPercent,
            roiMultiplier,
            partnerCost.setScale(2, RoundingMode.HALF_UP));

    return new AdminEconomicImpactResponse(
        from,
        to,
        normalizedCategory,
        normalizedVfp,
        availableCategories,
        summary,
        series,
        vfpDynamics,
        attendanceMatrix);
  }

  @Transactional(readOnly = true)
  public AdminDecisionSupportResponse getDecisionSupport(
      LocalDate from, LocalDate to, String category) {
    String normalizedCategory = normalizeCategoryFilter(category);

    Map<UUID, StoreCatalogProjection> storeMap = loadStoreMap();
    List<String> availableCategories = extractCategories(storeMap);
    Set<UUID> matchingStoreUids = filterStoreUids(storeMap, normalizedCategory);

    List<StoreRevenueDailyMetric> revenueRows =
        revenueRepository.findByMetricDateBetween(from, to).stream()
            .filter(r -> matchesStoreFilter(r.getStoreUid(), matchingStoreUids, normalizedCategory))
            .toList();
    List<StoreGiftRedemptionDailyMetric> giftRows =
        giftRepository.findByMetricDateBetween(from, to).stream()
            .filter(r -> matchesStoreFilter(r.getStoreUid(), matchingStoreUids, normalizedCategory))
            .toList();
    List<StorePointsDailyMetric> pointsRows =
        pointsRepository.findByMetricDateBetween(from, to).stream()
            .filter(r -> matchesStoreFilter(r.getStoreUid(), matchingStoreUids, normalizedCategory))
            .toList();
    List<StoreProductDailyMetric> productRows =
        productRepository.findByMetricDateBetween(from, to).stream()
            .filter(r -> matchesStoreFilter(r.getStoreUid(), matchingStoreUids, normalizedCategory))
            .toList();

    BigDecimal ccRev = BigDecimal.ZERO;
    long ccTx = 0L;
    BigDecimal physRev = BigDecimal.ZERO;
    long physTx = 0L;

    Map<LocalDate, MutableChannelPoint> channelByDate = new TreeMap<>();
    Map<UUID, MutableMerchant> merchants = new LinkedHashMap<>();

    for (StoreRevenueDailyMetric row : revenueRows) {
      MutableChannelPoint cp =
          channelByDate.computeIfAbsent(row.getMetricDate(), ignored -> new MutableChannelPoint());
      MutableMerchant m =
          merchants.computeIfAbsent(row.getStoreUid(), ignored -> new MutableMerchant());

      if (StoreRevenueDailyMetric.CHANNEL_CLICK_AND_COLLECT.equalsIgnoreCase(row.getChannel())) {
        ccRev = ccRev.add(row.getRevenueEur());
        ccTx += row.getTxCount();
        cp.ccRevenue = cp.ccRevenue.add(row.getRevenueEur());
        cp.ccTx += row.getTxCount();
        m.ccRevenue = m.ccRevenue.add(row.getRevenueEur());
      } else {
        physRev = physRev.add(row.getRevenueEur());
        physTx += row.getTxCount();
        cp.physRevenue = cp.physRevenue.add(row.getRevenueEur());
        cp.physTx += row.getTxCount();
        m.physRevenue = m.physRevenue.add(row.getRevenueEur());
      }
    }

    Map<UUID, MutableGift> giftsByUid = new LinkedHashMap<>();
    long totalGiftsRedeemed = 0L;
    BigDecimal totalGiftsValue = BigDecimal.ZERO;

    for (StoreGiftRedemptionDailyMetric row : giftRows) {
      totalGiftsRedeemed += row.getQuantityRedeemed();
      totalGiftsValue = totalGiftsValue.add(row.getMarketValueEur());

      MutableGift g =
          giftsByUid.computeIfAbsent(
              row.getGiftUid(), ignored -> new MutableGift(row.getGiftName()));
      g.quantity += row.getQuantityRedeemed();
      g.points += row.getPointsCostTotal();
      g.valueEur = g.valueEur.add(row.getMarketValueEur());

      MutableMerchant m =
          merchants.computeIfAbsent(row.getStoreUid(), ignored -> new MutableMerchant());
      m.giftsRedeemedCount += row.getQuantityRedeemed();
      m.giftsValueEur = m.giftsValueEur.add(row.getMarketValueEur());
    }

    for (StorePointsDailyMetric row : pointsRows) {
      MutableMerchant m =
          merchants.computeIfAbsent(row.getStoreUid(), ignored -> new MutableMerchant());
      m.pointsEarned = m.pointsEarned.add(row.getPointsEarned());
      m.pointsRedeemed = m.pointsRedeemed.add(row.getPointsRedeemed());
    }

    Map<String, MutableProduct> productsByKey = new LinkedHashMap<>();
    for (StoreProductDailyMetric row : productRows) {
      String key = row.getStoreUid() + "::" + row.getProductName();
      MutableProduct p =
          productsByKey.computeIfAbsent(
              key, ignored -> new MutableProduct(row.getStoreUid(), row.getProductName()));
      p.quantity += row.getQuantitySold();
      p.revenueEur = p.revenueEur.add(row.getRevenueEur());
    }

    BigDecimal totalRev = ccRev.add(physRev);
    long totalTx = ccTx + physTx;
    BigDecimal ccShare = computePercent(ccRev, totalRev);
    BigDecimal physShare = computePercent(physRev, totalRev);

    ChannelSummary channelSummary =
        new ChannelSummary(
            ccRev.setScale(2, RoundingMode.HALF_UP),
            ccTx,
            ccShare,
            physRev.setScale(2, RoundingMode.HALF_UP),
            physTx,
            physShare,
            totalRev.setScale(2, RoundingMode.HALF_UP),
            totalTx,
            totalGiftsRedeemed,
            totalGiftsValue.setScale(2, RoundingMode.HALF_UP),
            merchants.size());

    List<ChannelEvolutionPoint> channelSeries =
        channelByDate.entrySet().stream()
            .map(
                e ->
                    new ChannelEvolutionPoint(
                        e.getKey(),
                        e.getValue().ccRevenue.setScale(2, RoundingMode.HALF_UP),
                        e.getValue().physRevenue.setScale(2, RoundingMode.HALF_UP),
                        e.getValue().ccTx,
                        e.getValue().physTx))
            .toList();

    List<TopProductItem> topProducts =
        productsByKey.values().stream()
            .map(
                p ->
                    new TopProductItem(
                        p.productName,
                        p.storeUid,
                        resolveStoreName(storeMap, p.storeUid),
                        resolveStoreCategory(storeMap, p.storeUid),
                        p.quantity,
                        p.revenueEur.setScale(2, RoundingMode.HALF_UP)))
            .sorted(
                Comparator.comparingLong(TopProductItem::quantitySold)
                    .reversed()
                    .thenComparing(TopProductItem::revenueEur, Comparator.reverseOrder()))
            .limit(TOP_LIMIT)
            .toList();

    List<TopGiftItem> topGifts =
        giftsByUid.entrySet().stream()
            .map(
                e ->
                    new TopGiftItem(
                        e.getKey(),
                        e.getValue().giftName,
                        e.getValue().quantity,
                        e.getValue().points,
                        e.getValue().valueEur.setScale(2, RoundingMode.HALF_UP)))
            .sorted(Comparator.comparingLong(TopGiftItem::quantityRedeemed).reversed())
            .limit(TOP_LIMIT)
            .toList();

    List<TopMerchantItem> topMerchants =
        merchants.entrySet().stream()
            .map(
                e -> {
                  UUID storeUid = e.getKey();
                  MutableMerchant m = e.getValue();
                  BigDecimal storeTotalRev = m.ccRevenue.add(m.physRevenue);
                  return new TopMerchantItem(
                      storeUid,
                      resolveStoreName(storeMap, storeUid),
                      resolveStoreCategory(storeMap, storeUid),
                      storeTotalRev.setScale(2, RoundingMode.HALF_UP),
                      m.ccRevenue.setScale(2, RoundingMode.HALF_UP),
                      m.physRevenue.setScale(2, RoundingMode.HALF_UP),
                      m.pointsEarned.setScale(1, RoundingMode.HALF_UP),
                      m.pointsRedeemed.setScale(1, RoundingMode.HALF_UP),
                      m.giftsRedeemedCount,
                      m.giftsValueEur.setScale(2, RoundingMode.HALF_UP));
                })
            .sorted(
                Comparator.comparing(TopMerchantItem::totalRevenueEur)
                    .reversed()
                    .thenComparing(TopMerchantItem::pointsEarned, Comparator.reverseOrder()))
            .limit(TOP_LIMIT)
            .toList();

    return new AdminDecisionSupportResponse(
        from,
        to,
        normalizedCategory,
        availableCategories,
        channelSummary,
        channelSeries,
        topProducts,
        topGifts,
        topMerchants);
  }

  private VfpDynamics buildVfpDynamics(
      List<StoreVfpSegmentDailyMetric> vfpRows,
      List<StoreRevenueDailyMetric> fallbackRevenueRows) {
    BigDecimal vfpRev = BigDecimal.ZERO;
    long vfpTx = 0L;
    BigDecimal stdRev = BigDecimal.ZERO;
    long stdTx = 0L;
    Map<LocalDate, MutableVfpPoint> byDate = new TreeMap<>();

    if (!vfpRows.isEmpty()) {
      for (StoreVfpSegmentDailyMetric row : vfpRows) {
        MutableVfpPoint p =
            byDate.computeIfAbsent(row.getMetricDate(), ignored -> new MutableVfpPoint());
        if (StoreVfpSegmentDailyMetric.STATUS_VFP.equalsIgnoreCase(row.getVfpStatus())) {
          vfpRev = vfpRev.add(row.getRevenueEur());
          vfpTx += row.getTxCount();
          p.vfpRevenue = p.vfpRevenue.add(row.getRevenueEur());
          p.vfpTx += row.getTxCount();
        } else {
          stdRev = stdRev.add(row.getRevenueEur());
          stdTx += row.getTxCount();
          p.stdRevenue = p.stdRevenue.add(row.getRevenueEur());
          p.stdTx += row.getTxCount();
        }
      }
    } else {
      for (StoreRevenueDailyMetric row : fallbackRevenueRows) {
        MutableVfpPoint p =
            byDate.computeIfAbsent(row.getMetricDate(), ignored -> new MutableVfpPoint());
        stdRev = stdRev.add(row.getRevenueEur());
        stdTx += row.getTxCount();
        p.stdRevenue = p.stdRevenue.add(row.getRevenueEur());
        p.stdTx += row.getTxCount();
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
        computePercent(vfpRev, total),
        stdRev.setScale(2, RoundingMode.HALF_UP),
        stdTx,
        computePercent(stdRev, total),
        series);
  }

  private Map<UUID, StoreCatalogProjection> loadStoreMap() {
    Map<UUID, StoreCatalogProjection> map = new HashMap<>();
    for (StoreCatalogProjection p : storeCatalogRepository.findAll()) {
      map.put(p.getStoreUid(), p);
    }
    return map;
  }

  private List<String> extractCategories(Map<UUID, StoreCatalogProjection> storeMap) {
    return storeMap.values().stream()
        .map(StoreCatalogProjection::getCategory)
        .filter(c -> c != null && !c.isBlank())
        .distinct()
        .sorted()
        .toList();
  }

  private Set<UUID> filterStoreUids(
      Map<UUID, StoreCatalogProjection> storeMap, String normalizedCategory) {
    if (FILTER_ALL.equals(normalizedCategory)) {
      return storeMap.keySet();
    }
    Set<UUID> matching = new HashSet<>();
    for (StoreCatalogProjection p : storeMap.values()) {
      if (normalizedCategory.equalsIgnoreCase(p.getCategory())) {
        matching.add(p.getStoreUid());
      }
    }
    return matching;
  }

  private boolean matchesStoreFilter(
      UUID storeUid, Set<UUID> matchingStoreUids, String normalizedCategory) {
    if (FILTER_ALL.equals(normalizedCategory)) {
      return true;
    }
    return matchingStoreUids.contains(storeUid);
  }

  private String resolveStoreCategory(Map<UUID, StoreCatalogProjection> storeMap, UUID storeUid) {
    StoreCatalogProjection p = storeMap.get(storeUid);
    if (p != null && p.getCategory() != null && !p.getCategory().isBlank()) {
      return p.getCategory();
    }
    return DEFAULT_CATEGORY;
  }

  private String resolveStoreName(Map<UUID, StoreCatalogProjection> storeMap, UUID storeUid) {
    StoreCatalogProjection p = storeMap.get(storeUid);
    if (p != null && p.getStoreName() != null && !p.getStoreName().isBlank()) {
      return p.getStoreName();
    }
    return "Commerce " + storeUid.toString().substring(0, 8);
  }

  private String normalizeCategoryFilter(String category) {
    if (category == null || category.isBlank() || FILTER_ALL.equalsIgnoreCase(category.trim())) {
      return FILTER_ALL;
    }
    return category.trim();
  }

  private String normalizeVfpFilter(String vfpStatus) {
    if (vfpStatus == null || vfpStatus.isBlank() || FILTER_ALL.equalsIgnoreCase(vfpStatus.trim())) {
      return FILTER_ALL;
    }
    String upper = vfpStatus.trim().toUpperCase(Locale.ROOT);
    if (StoreVfpSegmentDailyMetric.STATUS_VFP.equals(upper)
        || StoreVfpSegmentDailyMetric.STATUS_STANDARD.equals(upper)) {
      return upper;
    }
    return FILTER_ALL;
  }

  private BigDecimal computePercent(BigDecimal part, BigDecimal total) {
    if (total == null || total.compareTo(BigDecimal.ZERO) <= 0) {
      return BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
    }
    return part.multiply(HUNDRED).divide(total, 1, RoundingMode.HALF_UP);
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

  private static final class MutableChannelPoint {
    BigDecimal ccRevenue = BigDecimal.ZERO;
    BigDecimal physRevenue = BigDecimal.ZERO;
    long ccTx;
    long physTx;
  }

  private static final class MutableGift {
    final String giftName;
    long quantity;
    long points;
    BigDecimal valueEur = BigDecimal.ZERO;

    MutableGift(String giftName) {
      this.giftName = giftName;
    }
  }

  private static final class MutableProduct {
    final UUID storeUid;
    final String productName;
    long quantity;
    BigDecimal revenueEur = BigDecimal.ZERO;

    MutableProduct(UUID storeUid, String productName) {
      this.storeUid = storeUid;
      this.productName = productName;
    }
  }

  private static final class MutableMerchant {
    BigDecimal ccRevenue = BigDecimal.ZERO;
    BigDecimal physRevenue = BigDecimal.ZERO;
    BigDecimal pointsEarned = BigDecimal.ZERO;
    BigDecimal pointsRedeemed = BigDecimal.ZERO;
    long giftsRedeemedCount;
    BigDecimal giftsValueEur = BigDecimal.ZERO;
  }
}

