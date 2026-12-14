package fr.miage.collectivit.observabilityservice.service;

import fr.miage.collectivit.observabilityservice.dto.AdminDecisionSupportResponse;
import fr.miage.collectivit.observabilityservice.dto.AdminDecisionSupportResponse.ChannelEvolutionPoint;
import fr.miage.collectivit.observabilityservice.dto.AdminDecisionSupportResponse.ChannelSummary;
import fr.miage.collectivit.observabilityservice.dto.AdminDecisionSupportResponse.TopGiftItem;
import fr.miage.collectivit.observabilityservice.dto.AdminDecisionSupportResponse.TopMerchantItem;
import fr.miage.collectivit.observabilityservice.dto.AdminDecisionSupportResponse.TopProductItem;
import fr.miage.collectivit.observabilityservice.entity.StoreCatalogProjection;
import fr.miage.collectivit.observabilityservice.entity.StoreGiftRedemptionDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StorePointsDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StoreProductDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StoreRevenueDailyMetric;
import fr.miage.collectivit.observabilityservice.repository.StoreGiftRedemptionDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StorePointsDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreProductDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreRevenueDailyMetricRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Computes strictly anonymized territorial decision support analytics (SLE-65). */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.LawOfDemeter", "PMD.CouplingBetweenObjects", "PMD.TooManyMethods"})
public class AdminDecisionSupportService {

  private static final int TOP_LIMIT = 10;

  private final AdminAnalyticsHelper helper;
  private final StoreRevenueDailyMetricRepository revenueRepository;
  private final StoreGiftRedemptionDailyMetricRepository giftRepository;
  private final StorePointsDailyMetricRepository pointsRepository;
  private final StoreProductDailyMetricRepository productRepository;

  @Transactional(readOnly = true)
  public AdminDecisionSupportResponse getDecisionSupport(
      LocalDate from, LocalDate to, String category) {
    String normalizedCategory = helper.normalizeCategoryFilter(category);

    Map<UUID, StoreCatalogProjection> storeMap = helper.loadStoreMap();
    Set<UUID> matchingStoreUids = helper.filterStoreUids(storeMap, normalizedCategory);

    Map<UUID, MutableMerchant> merchants = new LinkedHashMap<>();
    ChannelAggregation channelAgg =
        aggregateChannels(
            revenueRepository.findByMetricDateBetween(from, to),
            matchingStoreUids,
            normalizedCategory,
            merchants);
    GiftAggregation giftAgg =
        aggregateGifts(
            giftRepository.findByMetricDateBetween(from, to),
            matchingStoreUids,
            normalizedCategory,
            merchants);
    aggregatePoints(
        pointsRepository.findByMetricDateBetween(from, to),
        matchingStoreUids,
        normalizedCategory,
        merchants);
    List<TopProductItem> topProducts =
        aggregateTopProducts(
            productRepository.findByMetricDateBetween(from, to),
            matchingStoreUids,
            normalizedCategory,
            storeMap);

    ChannelSummary channelSummary = buildChannelSummary(channelAgg, giftAgg, merchants.size());
    List<ChannelEvolutionPoint> channelSeries = buildChannelSeries(channelAgg.byDate);
    List<TopGiftItem> topGifts = buildTopGifts(giftAgg.byUid);
    List<TopMerchantItem> topMerchants = buildTopMerchants(merchants, storeMap);

    return new AdminDecisionSupportResponse(
        from,
        to,
        normalizedCategory,
        helper.extractCategories(storeMap),
        channelSummary,
        channelSeries,
        topProducts,
        topGifts,
        topMerchants);
  }

  private ChannelAggregation aggregateChannels(
      List<StoreRevenueDailyMetric> rows,
      Set<UUID> matchingStoreUids,
      String normalizedCategory,
      Map<UUID, MutableMerchant> merchants) {
    ChannelAggregation agg = new ChannelAggregation();
    for (StoreRevenueDailyMetric row : rows) {
      if (helper.matchesStoreFilter(row.getStoreUid(), matchingStoreUids, normalizedCategory)) {
        agg.record(row, merchants);
      }
    }
    return agg;
  }

  private GiftAggregation aggregateGifts(
      List<StoreGiftRedemptionDailyMetric> rows,
      Set<UUID> matchingStoreUids,
      String normalizedCategory,
      Map<UUID, MutableMerchant> merchants) {
    GiftAggregation agg = new GiftAggregation();
    for (StoreGiftRedemptionDailyMetric row : rows) {
      if (helper.matchesStoreFilter(row.getStoreUid(), matchingStoreUids, normalizedCategory)) {
        agg.record(row, merchants);
      }
    }
    return agg;
  }

  private void aggregatePoints(
      List<StorePointsDailyMetric> rows,
      Set<UUID> matchingStoreUids,
      String normalizedCategory,
      Map<UUID, MutableMerchant> merchants) {
    for (StorePointsDailyMetric row : rows) {
      if (helper.matchesStoreFilter(row.getStoreUid(), matchingStoreUids, normalizedCategory)) {
        MutableMerchant m =
            merchants.computeIfAbsent(row.getStoreUid(), ignored -> createMerchant());
        m.pointsEarned = m.pointsEarned.add(row.getPointsEarned());
        m.pointsRedeemed = m.pointsRedeemed.add(row.getPointsRedeemed());
      }
    }
  }

  private List<TopProductItem> aggregateTopProducts(
      List<StoreProductDailyMetric> rows,
      Set<UUID> matchingStoreUids,
      String normalizedCategory,
      Map<UUID, StoreCatalogProjection> storeMap) {
    Map<String, MutableProduct> productsByKey = new LinkedHashMap<>();
    for (StoreProductDailyMetric row : rows) {
      if (helper.matchesStoreFilter(row.getStoreUid(), matchingStoreUids, normalizedCategory)) {
        String key = row.getStoreUid() + "::" + row.getProductName();
        MutableProduct p =
            productsByKey.computeIfAbsent(
                key, ignored -> createProduct(row.getStoreUid(), row.getProductName()));
        p.quantity += row.getQuantitySold();
        p.revenueEur = p.revenueEur.add(row.getRevenueEur());
      }
    }

    return productsByKey.values().stream()
        .map(
            p ->
                new TopProductItem(
                    p.productName,
                    p.storeUid,
                    helper.resolveStoreName(storeMap, p.storeUid),
                    helper.resolveStoreCategory(storeMap, p.storeUid),
                    p.quantity,
                    p.revenueEur.setScale(2, RoundingMode.HALF_UP)))
        .sorted(
            Comparator.comparingLong(TopProductItem::quantitySold)
                .reversed()
                .thenComparing(TopProductItem::revenueEur, Comparator.reverseOrder()))
        .limit(TOP_LIMIT)
        .toList();
  }

  private ChannelSummary buildChannelSummary(
      ChannelAggregation channelAgg, GiftAggregation giftAgg, int activeStores) {
    BigDecimal totalRev = channelAgg.ccRev.add(channelAgg.physRev);
    long totalTx = channelAgg.ccTx + channelAgg.physTx;

    return new ChannelSummary(
        channelAgg.ccRev.setScale(2, RoundingMode.HALF_UP),
        channelAgg.ccTx,
        helper.computePercent(channelAgg.ccRev, totalRev),
        channelAgg.physRev.setScale(2, RoundingMode.HALF_UP),
        channelAgg.physTx,
        helper.computePercent(channelAgg.physRev, totalRev),
        totalRev.setScale(2, RoundingMode.HALF_UP),
        totalTx,
        giftAgg.totalRedeemed,
        giftAgg.totalValue.setScale(2, RoundingMode.HALF_UP),
        activeStores);
  }

  private List<ChannelEvolutionPoint> buildChannelSeries(
      Map<LocalDate, MutableChannelPoint> byDate) {
    return byDate.entrySet().stream()
        .map(
            e ->
                new ChannelEvolutionPoint(
                    e.getKey(),
                    e.getValue().ccRevenue.setScale(2, RoundingMode.HALF_UP),
                    e.getValue().physRevenue.setScale(2, RoundingMode.HALF_UP),
                    e.getValue().ccTx,
                    e.getValue().physTx))
        .toList();
  }

  private List<TopGiftItem> buildTopGifts(Map<UUID, MutableGift> giftsByUid) {
    return giftsByUid.entrySet().stream()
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
  }

  private List<TopMerchantItem> buildTopMerchants(
      Map<UUID, MutableMerchant> merchants, Map<UUID, StoreCatalogProjection> storeMap) {
    return merchants.entrySet().stream()
        .map(
            e -> {
              UUID storeUid = e.getKey();
              MutableMerchant m = e.getValue();
              BigDecimal storeTotalRev = m.ccRevenue.add(m.physRevenue);
              return new TopMerchantItem(
                  storeUid,
                  helper.resolveStoreName(storeMap, storeUid),
                  helper.resolveStoreCategory(storeMap, storeUid),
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
  }

  private static MutableMerchant createMerchant() {
    return new MutableMerchant();
  }

  private static MutableProduct createProduct(UUID storeUid, String productName) {
    return new MutableProduct(storeUid, productName);
  }

  private static final class ChannelAggregation {
    BigDecimal ccRev = BigDecimal.ZERO;
    long ccTx;
    BigDecimal physRev = BigDecimal.ZERO;
    long physTx;
    final Map<LocalDate, MutableChannelPoint> byDate = new TreeMap<>();

    void record(StoreRevenueDailyMetric row, Map<UUID, MutableMerchant> merchants) {
      MutableChannelPoint cp =
          byDate.computeIfAbsent(row.getMetricDate(), ignored -> createChannelPoint());
      MutableMerchant m = merchants.computeIfAbsent(row.getStoreUid(), ignored -> createMerchant());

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

    private static MutableChannelPoint createChannelPoint() {
      return new MutableChannelPoint();
    }
  }

  private static final class GiftAggregation {
    long totalRedeemed;
    BigDecimal totalValue = BigDecimal.ZERO;
    final Map<UUID, MutableGift> byUid = new LinkedHashMap<>();

    void record(StoreGiftRedemptionDailyMetric row, Map<UUID, MutableMerchant> merchants) {
      totalRedeemed += row.getQuantityRedeemed();
      totalValue = totalValue.add(row.getMarketValueEur());

      MutableGift g =
          byUid.computeIfAbsent(row.getGiftUid(), ignored -> createGift(row.getGiftName()));
      g.quantity += row.getQuantityRedeemed();
      g.points += row.getPointsCostTotal();
      g.valueEur = g.valueEur.add(row.getMarketValueEur());

      MutableMerchant m = merchants.computeIfAbsent(row.getStoreUid(), ignored -> createMerchant());
      m.giftsRedeemedCount += row.getQuantityRedeemed();
      m.giftsValueEur = m.giftsValueEur.add(row.getMarketValueEur());
    }

    private static MutableGift createGift(String giftName) {
      return new MutableGift(giftName);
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
