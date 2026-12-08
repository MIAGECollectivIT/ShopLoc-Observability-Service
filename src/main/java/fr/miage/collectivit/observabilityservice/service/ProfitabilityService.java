package fr.miage.collectivit.observabilityservice.service;

import fr.miage.collectivit.observabilityservice.dto.ProfitabilityPeriod;
import fr.miage.collectivit.observabilityservice.dto.StoreProfitabilityResponse;
import fr.miage.collectivit.observabilityservice.dto.StoreProfitabilityResponse.DailyProfitabilityPoint;
import fr.miage.collectivit.observabilityservice.dto.StoreProfitabilityResponse.GiftSummary;
import fr.miage.collectivit.observabilityservice.dto.StoreProfitabilityResponse.PointsSummary;
import fr.miage.collectivit.observabilityservice.dto.StoreProfitabilityResponse.RevenueSummary;
import fr.miage.collectivit.observabilityservice.dto.StoreProfitabilityResponse.TopGiftItem;
import fr.miage.collectivit.observabilityservice.entity.StoreCatalogProjection;
import fr.miage.collectivit.observabilityservice.entity.StoreGiftRedemptionDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StorePointsDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StoreRevenueDailyMetric;
import fr.miage.collectivit.observabilityservice.exception.StoreAccessDeniedException;
import fr.miage.collectivit.observabilityservice.exception.StoreNotFoundException;
import fr.miage.collectivit.observabilityservice.repository.StoreCatalogProjectionRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreGiftRedemptionDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StorePointsDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreRevenueDailyMetricRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Computes private merchant profitability dashboards strictly from local EDA read-models in
 * observability-db (SLE-62 / SLE-332). Zero synchronous HTTP calls to Sales or Loyalty.
 */
@Service
@SuppressWarnings({
  "PMD.LawOfDemeter",
  "PMD.TooManyMethods",
  "PMD.ExcessiveImports",
  "PMD.CouplingBetweenObjects",
  "PMD.AvoidInstantiatingObjectsInLoops"
})
public class ProfitabilityService {

  private static final String ROLE_ADMIN = "ADMIN";

  private final StoreCatalogProjectionRepository storeCatalogRepository;
  private final StoreRevenueDailyMetricRepository revenueMetricRepository;
  private final StorePointsDailyMetricRepository pointsMetricRepository;
  private final StoreGiftRedemptionDailyMetricRepository giftMetricRepository;
  private final AnalyticsSyncService analyticsSyncService;
  private final Clock clock;

  @Autowired
  public ProfitabilityService(
      StoreCatalogProjectionRepository storeCatalogRepository,
      StoreRevenueDailyMetricRepository revenueMetricRepository,
      StorePointsDailyMetricRepository pointsMetricRepository,
      StoreGiftRedemptionDailyMetricRepository giftMetricRepository,
      AnalyticsSyncService analyticsSyncService) {
    this(
        storeCatalogRepository,
        revenueMetricRepository,
        pointsMetricRepository,
        giftMetricRepository,
        analyticsSyncService,
        Clock.systemUTC());
  }

  ProfitabilityService(
      StoreCatalogProjectionRepository storeCatalogRepository,
      StoreRevenueDailyMetricRepository revenueMetricRepository,
      StorePointsDailyMetricRepository pointsMetricRepository,
      StoreGiftRedemptionDailyMetricRepository giftMetricRepository,
      AnalyticsSyncService analyticsSyncService,
      Clock clock) {
    this.storeCatalogRepository = storeCatalogRepository;
    this.revenueMetricRepository = revenueMetricRepository;
    this.pointsMetricRepository = pointsMetricRepository;
    this.giftMetricRepository = giftMetricRepository;
    this.analyticsSyncService = analyticsSyncService;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public StoreProfitabilityResponse getStoreProfitability(
      UUID storeUid, ProfitabilityPeriod period, String callerUserId, String callerRole) {
    StoreCatalogProjection store = resolveTargetStore(storeUid);
    verifyCallerAccess(store, callerUserId, callerRole);

    LocalDate to = LocalDate.now(clock.withZone(ZoneOffset.UTC));
    LocalDate from = to.minusDays(period.getDays() - 1L);

    List<StoreRevenueDailyMetric> revenueRows =
        revenueMetricRepository.findByStoreUidAndMetricDateBetween(storeUid, from, to);
    List<StorePointsDailyMetric> pointsRows =
        pointsMetricRepository.findByStoreUidInAndMetricDateBetween(List.of(storeUid), from, to);
    List<StoreGiftRedemptionDailyMetric> giftRows =
        giftMetricRepository.findByStoreUidAndMetricDateBetween(storeUid, from, to);

    RevenueSummary revenueSummary = buildRevenueSummary(revenueRows);
    PointsSummary pointsSummary = buildPointsSummary(pointsRows);
    GiftSummary giftSummary = buildGiftSummary(giftRows);
    List<DailyProfitabilityPoint> timeSeries =
        buildTimeSeries(from, to, revenueRows, pointsRows);

    return new StoreProfitabilityResponse(
        storeUid,
        period.getCode(),
        from,
        to,
        revenueSummary,
        pointsSummary,
        giftSummary,
        timeSeries);
  }

  private StoreCatalogProjection resolveTargetStore(UUID storeUid) {
    Optional<StoreCatalogProjection> existing = storeCatalogRepository.findById(storeUid);
    if (existing.isPresent()) {
      return existing.get();
    }
    if (analyticsSyncService != null) {
      analyticsSyncService.syncStoreCatalog();
      Optional<StoreCatalogProjection> refreshed = storeCatalogRepository.findById(storeUid);
      if (refreshed.isPresent()) {
        return refreshed.get();
      }
    }
    throw new StoreNotFoundException(storeUid);
  }

  private static void verifyCallerAccess(
      StoreCatalogProjection store, String callerUserId, String callerRole) {
    if (ROLE_ADMIN.equalsIgnoreCase(callerRole)) {
      return;
    }
    if (store.getOwnerUid() != null
        && callerUserId != null
        && store.getOwnerUid().toString().equals(callerUserId.trim())) {
      return;
    }
    throw new StoreAccessDeniedException(
        "Accès refusé : seul le commerçant propriétaire ou un administrateur peut consulter la "
            + "rentabilité de ce commerce.");
  }

  private static RevenueSummary buildRevenueSummary(List<StoreRevenueDailyMetric> rows) {
    BigDecimal clickAndCollect = zeroEur();
    BigDecimal physical = zeroEur();
    long ccTx = 0L;
    long physTx = 0L;

    for (StoreRevenueDailyMetric row : rows) {
      BigDecimal amount = row.getRevenueEur() != null ? row.getRevenueEur() : zeroEur();
      if (StoreRevenueDailyMetric.CHANNEL_CLICK_AND_COLLECT.equalsIgnoreCase(row.getChannel())) {
        clickAndCollect = clickAndCollect.add(amount);
        ccTx += row.getTxCount();
      } else {
        physical = physical.add(amount);
        physTx += row.getTxCount();
      }
    }
    BigDecimal total = clickAndCollect.add(physical).setScale(2, RoundingMode.HALF_UP);
    return new RevenueSummary(
        total,
        clickAndCollect.setScale(2, RoundingMode.HALF_UP),
        physical.setScale(2, RoundingMode.HALF_UP),
        ccTx + physTx,
        ccTx,
        physTx);
  }

  private static PointsSummary buildPointsSummary(List<StorePointsDailyMetric> rows) {
    BigDecimal earned = BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
    BigDecimal redeemed = BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
    long earnTx = 0L;
    long redeemTx = 0L;

    for (StorePointsDailyMetric row : rows) {
      if (row.getPointsEarned() != null) {
        earned = earned.add(row.getPointsEarned());
      }
      if (row.getPointsRedeemed() != null) {
        redeemed = redeemed.add(row.getPointsRedeemed());
      }
      earnTx += row.getEarnTxCount();
      redeemTx += row.getRedeemTxCount();
    }
    BigDecimal net = earned.subtract(redeemed).setScale(1, RoundingMode.HALF_UP);
    return new PointsSummary(
        earned.setScale(1, RoundingMode.HALF_UP),
        redeemed.setScale(1, RoundingMode.HALF_UP),
        net,
        earnTx,
        redeemTx);
  }

  private static GiftSummary buildGiftSummary(List<StoreGiftRedemptionDailyMetric> rows) {
    Map<UUID, GiftAccumulator> byGift = new HashMap<>();
    long totalQuantity = 0L;
    BigDecimal totalMarketValue = zeroEur();

    for (StoreGiftRedemptionDailyMetric row : rows) {
      totalQuantity += row.getQuantityRedeemed();
      BigDecimal val = row.getMarketValueEur() != null ? row.getMarketValueEur() : zeroEur();
      totalMarketValue = totalMarketValue.add(val);

      GiftAccumulator acc =
          byGift.computeIfAbsent(
              row.getGiftUid(), k -> new GiftAccumulator(row.getGiftUid(), row.getGiftName()));
      acc.add(row.getGiftName(), row.getQuantityRedeemed(), row.getPointsCostTotal(), val);
    }

    List<TopGiftItem> topGifts =
        byGift.values().stream()
            .map(GiftAccumulator::toTopGiftItem)
            .sorted(
                Comparator.comparingLong(TopGiftItem::quantityRedeemed)
                    .reversed()
                    .thenComparing(TopGiftItem::totalMarketValueEur, Comparator.reverseOrder()))
            .toList();

    return new GiftSummary(
        totalQuantity, totalMarketValue.setScale(2, RoundingMode.HALF_UP), topGifts);
  }

  private static List<DailyProfitabilityPoint> buildTimeSeries(
      LocalDate from,
      LocalDate to,
      List<StoreRevenueDailyMetric> revenueRows,
      List<StorePointsDailyMetric> pointsRows) {
    Map<LocalDate, BigDecimal> ccByDay = new HashMap<>();
    Map<LocalDate, BigDecimal> physByDay = new HashMap<>();
    for (StoreRevenueDailyMetric row : revenueRows) {
      BigDecimal amount = row.getRevenueEur() != null ? row.getRevenueEur() : zeroEur();
      if (StoreRevenueDailyMetric.CHANNEL_CLICK_AND_COLLECT.equalsIgnoreCase(row.getChannel())) {
        ccByDay.merge(row.getMetricDate(), amount, BigDecimal::add);
      } else {
        physByDay.merge(row.getMetricDate(), amount, BigDecimal::add);
      }
    }

    Map<LocalDate, BigDecimal> earnedByDay = new HashMap<>();
    Map<LocalDate, BigDecimal> redeemedByDay = new HashMap<>();
    for (StorePointsDailyMetric row : pointsRows) {
      if (row.getPointsEarned() != null) {
        earnedByDay.merge(row.getMetricDate(), row.getPointsEarned(), BigDecimal::add);
      }
      if (row.getPointsRedeemed() != null) {
        redeemedByDay.merge(row.getMetricDate(), row.getPointsRedeemed(), BigDecimal::add);
      }
    }

    List<DailyProfitabilityPoint> series = new ArrayList<>();
    for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
      BigDecimal cc = ccByDay.getOrDefault(day, zeroEur()).setScale(2, RoundingMode.HALF_UP);
      BigDecimal phys = physByDay.getOrDefault(day, zeroEur()).setScale(2, RoundingMode.HALF_UP);
      BigDecimal totalRev = cc.add(phys).setScale(2, RoundingMode.HALF_UP);
      BigDecimal earned =
          earnedByDay
              .getOrDefault(day, BigDecimal.ZERO)
              .setScale(1, RoundingMode.HALF_UP);
      BigDecimal redeemed =
          redeemedByDay
              .getOrDefault(day, BigDecimal.ZERO)
              .setScale(1, RoundingMode.HALF_UP);
      series.add(new DailyProfitabilityPoint(day, cc, phys, totalRev, earned, redeemed));
    }
    return series;
  }

  private static BigDecimal zeroEur() {
    return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
  }

  private static final class GiftAccumulator {
    private final UUID giftUid;
    private String giftName;
    private long quantity;
    private long pointsCost;
    private BigDecimal marketValue = zeroEur();

    private GiftAccumulator(UUID giftUid, String giftName) {
      this.giftUid = giftUid;
      this.giftName = giftName;
    }

    private void add(String name, long qty, long pts, BigDecimal value) {
      if (name != null && !name.isBlank()) {
        this.giftName = name;
      }
      this.quantity += qty;
      this.pointsCost += pts;
      this.marketValue = this.marketValue.add(value);
    }

    private TopGiftItem toTopGiftItem() {
      BigDecimal totalVal = marketValue.setScale(2, RoundingMode.HALF_UP);
      BigDecimal unitVal =
          quantity > 0
              ? totalVal.divide(BigDecimal.valueOf(quantity), 2, RoundingMode.HALF_UP)
              : zeroEur();
      return new TopGiftItem(giftUid, giftName, quantity, pointsCost, unitVal, totalVal);
    }
  }
}
