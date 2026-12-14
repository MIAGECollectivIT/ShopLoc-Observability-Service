package fr.miage.collectivit.observabilityservice.service;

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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Builds the daily per-shop CSV export (one row per shop and day, with all sold products aggregated
 * in a single cell).
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings({"PMD.LawOfDemeter", "PMD.CouplingBetweenObjects"})
public class AdminShopsCsvBuilder {

  private final AdminAnalyticsHelper helper;
  private final StoreRevenueDailyMetricRepository revenueRepository;
  private final StoreProductDailyMetricRepository productRepository;
  private final StoreGiftRedemptionDailyMetricRepository giftRepository;
  private final StorePointsDailyMetricRepository pointsRepository;

  public String buildShopsCsv(LocalDate from, LocalDate to, char sep) {
    Map<UUID, StoreCatalogProjection> storeMap = helper.loadStoreMap();
    Map<String, ShopDailyAccumulator> accumulators = new LinkedHashMap<>();

    collectRevenue(from, to, accumulators);
    Map<String, List<String>> productsByStoreDate = collectProducts(from, to, accumulators);
    Map<String, List<String>> giftsByStoreDate = new HashMap<>();
    Map<String, Long> giftPointsByStoreDate = new HashMap<>();
    collectGifts(from, to, accumulators, giftsByStoreDate, giftPointsByStoreDate);
    Map<String, BigDecimal> pointsByStoreDate = collectPoints(from, to);

    List<ShopDailyAccumulator> sorted =
        accumulators.values().stream()
            .sorted(
                Comparator.comparing(ShopDailyAccumulator::getDate)
                    .reversed()
                    .thenComparing(acc -> resolveStoreName(storeMap, acc.storeUid)))
            .toList();

    StringBuilder sb = new StringBuilder();
    AdminCsvExportService.appendCsvRow(
        sb,
        sep,
        "date",
        "magasin",
        "categorie_magasin",
        "ca_click_and_collect_eur",
        "nb_ventes_click_and_collect",
        "ca_physique_eur",
        "nb_ventes_physique",
        "ca_total_eur",
        "points_fidelite_distribues_transactions",
        "produits_vendus",
        "cadeaux_offerts",
        "points_cadeaux_recoltes");

    for (ShopDailyAccumulator acc : sorted) {
      String key = storeDateKey(acc.storeUid, acc.date);
      BigDecimal totalEur = acc.clickAndCollectEur.add(acc.physicalEur);
      String productsCell = String.join(" | ", productsByStoreDate.getOrDefault(key, List.of()));
      String giftsCell = String.join(" | ", giftsByStoreDate.getOrDefault(key, List.of()));
      long giftPoints = giftPointsByStoreDate.getOrDefault(key, 0L);
      BigDecimal points = pointsByStoreDate.getOrDefault(key, BigDecimal.ZERO);

      AdminCsvExportService.appendCsvRow(
          sb,
          sep,
          acc.date.toString(),
          resolveStoreName(storeMap, acc.storeUid),
          helper.resolveStoreCategory(storeMap, acc.storeUid),
          acc.clickAndCollectEur.setScale(2, RoundingMode.HALF_UP).toPlainString(),
          String.valueOf(acc.clickAndCollectTx),
          acc.physicalEur.setScale(2, RoundingMode.HALF_UP).toPlainString(),
          String.valueOf(acc.physicalTx),
          totalEur.setScale(2, RoundingMode.HALF_UP).toPlainString(),
          points.setScale(1, RoundingMode.HALF_UP).toPlainString(),
          productsCell,
          giftsCell,
          String.valueOf(giftPoints));
    }
    return sb.toString();
  }

  private void collectRevenue(
      LocalDate from, LocalDate to, Map<String, ShopDailyAccumulator> accumulators) {
    for (StoreRevenueDailyMetric row : revenueRepository.findByMetricDateBetween(from, to)) {
      ShopDailyAccumulator acc =
          accumulators.computeIfAbsent(
              storeDateKey(row.getStoreUid(), row.getMetricDate()),
              ignored -> createAccumulator(row.getStoreUid(), row.getMetricDate()));
      if (StoreRevenueDailyMetric.CHANNEL_CLICK_AND_COLLECT.equalsIgnoreCase(row.getChannel())) {
        acc.clickAndCollectEur = acc.clickAndCollectEur.add(row.getRevenueEur());
        acc.clickAndCollectTx += row.getTxCount();
      } else {
        acc.physicalEur = acc.physicalEur.add(row.getRevenueEur());
        acc.physicalTx += row.getTxCount();
      }
    }
  }

  private Map<String, List<String>> collectProducts(
      LocalDate from, LocalDate to, Map<String, ShopDailyAccumulator> accumulators) {
    Map<String, List<String>> productsByStoreDate = new HashMap<>();
    for (StoreProductDailyMetric row : productRepository.findByMetricDateBetween(from, to)) {
      String key = storeDateKey(row.getStoreUid(), row.getMetricDate());
      accumulators.computeIfAbsent(
          key, ignored -> createAccumulator(row.getStoreUid(), row.getMetricDate()));
      productsByStoreDate
          .computeIfAbsent(key, ignored -> createList())
          .add(row.getProductName() + " x" + row.getQuantitySold());
    }
    return productsByStoreDate;
  }

  private void collectGifts(
      LocalDate from,
      LocalDate to,
      Map<String, ShopDailyAccumulator> accumulators,
      Map<String, List<String>> giftsByStoreDate,
      Map<String, Long> giftPointsByStoreDate) {
    for (StoreGiftRedemptionDailyMetric row : giftRepository.findByMetricDateBetween(from, to)) {
      String key = storeDateKey(row.getStoreUid(), row.getMetricDate());
      accumulators.computeIfAbsent(
          key, ignored -> createAccumulator(row.getStoreUid(), row.getMetricDate()));
      giftsByStoreDate
          .computeIfAbsent(key, ignored -> createList())
          .add(row.getGiftName() + " x" + row.getQuantityRedeemed());
      giftPointsByStoreDate.merge(key, row.getPointsCostTotal(), Long::sum);
    }
  }

  private Map<String, BigDecimal> collectPoints(LocalDate from, LocalDate to) {
    Map<String, BigDecimal> pointsByStoreDate = new HashMap<>();
    for (StorePointsDailyMetric row : pointsRepository.findByMetricDateBetween(from, to)) {
      String key = storeDateKey(row.getStoreUid(), row.getMetricDate());
      pointsByStoreDate.merge(key, row.getPointsEarned(), BigDecimal::add);
    }
    return pointsByStoreDate;
  }

  private String resolveStoreName(Map<UUID, StoreCatalogProjection> storeMap, UUID storeUid) {
    StoreCatalogProjection store = storeMap.get(storeUid);
    if (store != null && store.getStoreName() != null && !store.getStoreName().isBlank()) {
      return store.getStoreName();
    }
    return storeUid != null ? storeUid.toString() : "Boutique inconnue";
  }

  private static String storeDateKey(UUID storeUid, LocalDate date) {
    return storeUid + "::" + date;
  }

  private static ShopDailyAccumulator createAccumulator(UUID storeUid, LocalDate date) {
    return new ShopDailyAccumulator(storeUid, date);
  }

  private static List<String> createList() {
    return new ArrayList<>();
  }

  private static final class ShopDailyAccumulator {
    private final UUID storeUid;
    private final LocalDate date;
    private BigDecimal clickAndCollectEur = BigDecimal.ZERO;
    private long clickAndCollectTx;
    private BigDecimal physicalEur = BigDecimal.ZERO;
    private long physicalTx;

    private ShopDailyAccumulator(UUID storeUid, LocalDate date) {
      this.storeUid = storeUid;
      this.date = date;
    }

    private LocalDate getDate() {
      return date;
    }
  }
}
