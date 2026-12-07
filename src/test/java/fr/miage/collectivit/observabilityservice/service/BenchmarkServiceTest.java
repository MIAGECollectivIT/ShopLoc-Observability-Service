package fr.miage.collectivit.observabilityservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.miage.collectivit.observabilityservice.client.LoyaltyServiceClient;
import fr.miage.collectivit.observabilityservice.client.LoyaltyServiceClient.StoreLoyaltyRateDto;
import fr.miage.collectivit.observabilityservice.dto.BenchmarkPeriod;
import fr.miage.collectivit.observabilityservice.dto.StoreBenchmarkResponse;
import fr.miage.collectivit.observabilityservice.entity.StoreCatalogProjection;
import fr.miage.collectivit.observabilityservice.entity.StorePointsDailyMetric;
import fr.miage.collectivit.observabilityservice.exception.StoreAccessDeniedException;
import fr.miage.collectivit.observabilityservice.exception.StoreNotFoundException;
import fr.miage.collectivit.observabilityservice.repository.StoreCatalogProjectionRepository;
import fr.miage.collectivit.observabilityservice.repository.StorePointsDailyMetricRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("BenchmarkService Unit Tests (SLE-63 / SLE-314)")
class BenchmarkServiceTest {

  private static final UUID OWNER_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
  private static final UUID OWNER_B = UUID.fromString("22222222-2222-2222-2222-222222222222");
  private static final UUID STORE_A = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
  private static final UUID STORE_B = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000002");
  private static final UUID STORE_C = UUID.fromString("cccccccc-0000-0000-0000-000000000003");
  private static final UUID STORE_D = UUID.fromString("dddddddd-0000-0000-0000-000000000004");
  private static final UUID STORE_E = UUID.fromString("eeeeeeee-0000-0000-0000-000000000005");
  private static final UUID STORE_SOLO = UUID.fromString("ffffffff-0000-0000-0000-000000000006");
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC);

  @Mock private StoreCatalogProjectionRepository storeCatalogRepository;
  @Mock private StorePointsDailyMetricRepository dailyMetricRepository;
  @Mock private AnalyticsSyncService analyticsSyncService;
  @Mock private LoyaltyServiceClient loyaltyServiceClient;

  private BenchmarkService benchmarkService;

  @BeforeEach
  void setUp() {
    benchmarkService =
        new BenchmarkService(
            storeCatalogRepository,
            dailyMetricRepository,
            analyticsSyncService,
            loyaltyServiceClient,
            FIXED_CLOCK,
            2);
  }

  @Test
  @DisplayName(
      "Should compute exact sector averages including zero-activity active peers and exclude revoked stores")
  void shouldComputeSectorAveragesAndBreakdown() {
    Instant syncedAt = Instant.parse("2026-12-01T10:00:00Z");
    StoreCatalogProjection storeA = activeStore(STORE_A, "Alimentation", OWNER_A, syncedAt);
    StoreCatalogProjection storeB = activeStore(STORE_B, "Alimentation", OWNER_B, syncedAt);
    StoreCatalogProjection storeC = activeStore(STORE_C, "Alimentation", OWNER_B, syncedAt);

    when(storeCatalogRepository.findById(STORE_A)).thenReturn(Optional.of(storeA));
    when(storeCatalogRepository.findByStatusIgnoreCase(StoreCatalogProjection.STATUS_ACTIVE))
        .thenReturn(List.of(storeA, storeB, storeC));

    // Store A: 300 EARN (200 phys + 100 C&C), 120 REDEEM (phys)
    // Store B: 150 EARN (phys), 30 REDEEM (C&C)
    // Store C: 0 points on period (still active -> included in divisor = 3!)
    // Sector totals: 450 EARN -> avg 150.0 ; 150 REDEEM -> avg 50.0 ; sector rate = 33.3%
    List<StorePointsDailyMetric> metrics =
        List.of(
            metric(STORE_A, LocalDate.of(2026, 11, 20), "PHYSICAL_PAYMENT", "200.0", "0.0", 10, 0),
            metric(
                STORE_A,
                LocalDate.of(2026, 11, 22),
                "ORDER_CLICK_AND_COLLECT",
                "100.0",
                "0.0",
                5,
                0),
            metric(STORE_A, LocalDate.of(2026, 11, 25), "PHYSICAL_GIFT", "0.0", "120.0", 0, 4),
            metric(STORE_B, LocalDate.of(2026, 11, 20), "PHYSICAL_PAYMENT", "150.0", "0.0", 8, 0),
            metric(STORE_B, LocalDate.of(2026, 11, 26), "CLICK_COLLECT_GIFT", "0.0", "30.0", 0, 2));

    when(dailyMetricRepository.findByStoreUidInAndMetricDateBetween(anyCollection(), any(), any()))
        .thenReturn(metrics);
    when(loyaltyServiceClient.fetchStoreLoyaltyRate(STORE_A))
        .thenReturn(new StoreLoyaltyRateDto(new BigDecimal("2.00"), new BigDecimal("1.0")));

    StoreBenchmarkResponse response =
        benchmarkService.getStoreBenchmark(
            STORE_A, BenchmarkPeriod.DAYS_30, OWNER_A.toString(), "MERCHANT");

    assertThat(response.available()).isTrue();
    assertThat(response.unavailableReason()).isNull();
    assertThat(response.category()).isEqualTo("Alimentation");
    assertThat(response.comparisonScope()).isEqualTo(BenchmarkService.SCOPE_OWN_CATEGORY);
    assertThat(response.comparisonCategory()).isEqualTo("Alimentation");
    assertThat(response.availableCategories()).containsExactly("Alimentation");
    assertThat(response.sectorStoreCount()).isEqualTo(3);
    assertThat(response.granularity()).isEqualTo("DAY");
    assertThat(response.timeSeries()).hasSize(30);

    assertThat(response.loyaltyRate().euroAmount()).isEqualByComparingTo("2.00");
    assertThat(response.loyaltyRate().pointsReward()).isEqualByComparingTo("1.0");

    assertThat(response.storeMetrics().pointsEarned()).isEqualByComparingTo("300.0");
    assertThat(response.storeMetrics().pointsRedeemed()).isEqualByComparingTo("120.0");
    assertThat(response.storeMetrics().pointsEarnedEuroValue()).isEqualByComparingTo("600.00");
    assertThat(response.storeMetrics().pointsRedeemedEuroValue()).isEqualByComparingTo("240.00");
    assertThat(response.storeMetrics().redemptionRatePercent()).isEqualByComparingTo("40.0");

    assertThat(response.sectorAverage().pointsEarned()).isEqualByComparingTo("150.0");
    assertThat(response.sectorAverage().pointsRedeemed()).isEqualByComparingTo("50.0");
    assertThat(response.sectorAverage().redemptionRatePercent()).isEqualByComparingTo("33.3");

    // Store A is +100.0% above sector avg earned and +140.0% above sector avg redeemed
    assertThat(response.comparison().pointsEarnedDeltaPercent()).isEqualByComparingTo("100.0");
    assertThat(response.comparison().pointsRedeemedDeltaPercent()).isEqualByComparingTo("140.0");
    assertThat(response.comparison().redemptionRateDeltaPoints()).isEqualByComparingTo("6.7");

    assertThat(response.channelBreakdown()).hasSize(2);
    assertThat(response.channelBreakdown().get(0).channel()).isEqualTo("PHYSICAL");
    assertThat(response.channelBreakdown().get(0).storePointsEarned())
        .isEqualByComparingTo("200.0");
    assertThat(response.channelBreakdown().get(0).sectorAvgPointsEarned())
        .isEqualByComparingTo("116.7");
  }

  @Test
  @DisplayName(
      "Should compare store against another category without polluting peer averages with target store")
  void shouldCompareAgainstAnotherCategoryWithoutPollution() {
    Instant syncedAt = Instant.parse("2026-12-01T10:00:00Z");
    StoreCatalogProjection storeA = activeStore(STORE_A, "Alimentation", OWNER_A, syncedAt);
    StoreCatalogProjection storeB = activeStore(STORE_B, "Alimentation", OWNER_B, syncedAt);
    StoreCatalogProjection storeD = activeStore(STORE_D, "Bijouterie", OWNER_B, syncedAt);
    StoreCatalogProjection storeE = activeStore(STORE_E, "Bijouterie", OWNER_B, syncedAt);
    StoreCatalogProjection storeSolo = activeStore(STORE_SOLO, "Restauration", OWNER_B, syncedAt);

    when(storeCatalogRepository.findById(STORE_A)).thenReturn(Optional.of(storeA));
    when(storeCatalogRepository.findByStatusIgnoreCase(StoreCatalogProjection.STATUS_ACTIVE))
        .thenReturn(List.of(storeA, storeB, storeD, storeE, storeSolo));

    // Store A (Alimentation): 300 earned, 60 redeemed
    // Bijouterie peers: Store D (100 earned, 20 redeemed) + Store E (200 earned, 80 redeemed)
    // Expected Bijouterie avg: (100+200)/2 = 150.0 earned ; (20+80)/2 = 50.0 redeemed
    List<StorePointsDailyMetric> metrics =
        List.of(
            metric(STORE_A, LocalDate.of(2026, 11, 20), "PHYSICAL_PAYMENT", "300.0", "60.0", 10, 2),
            metric(STORE_D, LocalDate.of(2026, 11, 20), "PHYSICAL_PAYMENT", "100.0", "20.0", 4, 1),
            metric(STORE_E, LocalDate.of(2026, 11, 20), "PHYSICAL_PAYMENT", "200.0", "80.0", 6, 3));

    when(dailyMetricRepository.findByStoreUidInAndMetricDateBetween(anyCollection(), any(), any()))
        .thenReturn(metrics);
    when(loyaltyServiceClient.fetchStoreLoyaltyRate(STORE_A))
        .thenReturn(StoreLoyaltyRateDto.defaultRate());

    StoreBenchmarkResponse response =
        benchmarkService.getStoreBenchmark(
            STORE_A, BenchmarkPeriod.DAYS_30, "bijouterie", OWNER_A.toString(), "MERCHANT");

    assertThat(response.available()).isTrue();
    assertThat(response.category()).isEqualTo("Alimentation");
    assertThat(response.comparisonScope()).isEqualTo(BenchmarkService.SCOPE_OTHER_CATEGORY);
    assertThat(response.comparisonCategory()).isEqualTo("Bijouterie");
    // Singleton category "Restauration" must be excluded from availableCategories
    assertThat(response.availableCategories()).containsExactly("Alimentation", "Bijouterie");
    assertThat(response.sectorStoreCount()).isEqualTo(2);

    assertThat(response.storeMetrics().pointsEarned()).isEqualByComparingTo("300.0");
    assertThat(response.storeMetrics().pointsRedeemed()).isEqualByComparingTo("60.0");
    assertThat(response.sectorAverage().pointsEarned()).isEqualByComparingTo("150.0");
    assertThat(response.sectorAverage().pointsRedeemed()).isEqualByComparingTo("50.0");
    assertThat(response.comparison().pointsEarnedDeltaPercent()).isEqualByComparingTo("100.0");
  }

  @Test
  @DisplayName("Should compare store against all active stores across network when scope is ALL")
  void shouldCompareAgainstAllStoresInNetwork() {
    Instant syncedAt = Instant.parse("2026-12-01T10:00:00Z");
    StoreCatalogProjection soloStore = activeStore(STORE_SOLO, "Restauration", OWNER_A, syncedAt);
    StoreCatalogProjection storeA = activeStore(STORE_A, "Alimentation", OWNER_B, syncedAt);
    StoreCatalogProjection storeB = activeStore(STORE_B, "Alimentation", OWNER_B, syncedAt);

    when(storeCatalogRepository.findById(STORE_SOLO)).thenReturn(Optional.of(soloStore));
    when(storeCatalogRepository.findByStatusIgnoreCase(StoreCatalogProjection.STATUS_ACTIVE))
        .thenReturn(List.of(soloStore, storeA, storeB));

    // SoloStore: 90 earned, 30 redeemed ; StoreA: 120 earned, 60 redeemed ; StoreB: 90 earned, 0
    // Network total: 300 earned / 3 = 100.0 ; 90 redeemed / 3 = 30.0
    List<StorePointsDailyMetric> metrics =
        List.of(
            metric(
                STORE_SOLO, LocalDate.of(2026, 11, 20), "PHYSICAL_PAYMENT", "90.0", "30.0", 3, 1),
            metric(STORE_A, LocalDate.of(2026, 11, 20), "PHYSICAL_PAYMENT", "120.0", "60.0", 4, 2),
            metric(STORE_B, LocalDate.of(2026, 11, 20), "PHYSICAL_PAYMENT", "90.0", "0.0", 3, 0));

    when(dailyMetricRepository.findByStoreUidInAndMetricDateBetween(anyCollection(), any(), any()))
        .thenReturn(metrics);
    when(loyaltyServiceClient.fetchStoreLoyaltyRate(STORE_SOLO))
        .thenReturn(StoreLoyaltyRateDto.defaultRate());

    StoreBenchmarkResponse response =
        benchmarkService.getStoreBenchmark(
            STORE_SOLO, BenchmarkPeriod.DAYS_30, "ALL", OWNER_A.toString(), "MERCHANT");

    assertThat(response.available()).isTrue();
    assertThat(response.category()).isEqualTo("Restauration");
    assertThat(response.comparisonScope()).isEqualTo(BenchmarkService.SCOPE_ALL);
    assertThat(response.comparisonCategory()).isNull();
    assertThat(response.sectorStoreCount()).isEqualTo(3);
    assertThat(response.availableCategories()).containsExactly("Alimentation");
    assertThat(response.storeMetrics().pointsEarned()).isEqualByComparingTo("90.0");
    assertThat(response.sectorAverage().pointsEarned()).isEqualByComparingTo("100.0");
    assertThat(response.sectorAverage().pointsRedeemed()).isEqualByComparingTo("30.0");
  }

  @Test
  @DisplayName(
      "Should automatically disable benchmark when only one active store exists in category (CA3)")
  void shouldDisableBenchmarkWhenOnlyOneActiveStoreInCategory() {
    Instant syncedAt = Instant.parse("2026-12-01T10:00:00Z");
    StoreCatalogProjection soloStore = activeStore(STORE_A, "Restauration", OWNER_A, syncedAt);
    StoreCatalogProjection peer1 = activeStore(STORE_B, "Alimentation", OWNER_B, syncedAt);
    StoreCatalogProjection peer2 = activeStore(STORE_C, "Alimentation", OWNER_B, syncedAt);

    when(storeCatalogRepository.findById(STORE_A)).thenReturn(Optional.of(soloStore));
    when(storeCatalogRepository.findByStatusIgnoreCase(StoreCatalogProjection.STATUS_ACTIVE))
        .thenReturn(List.of(soloStore, peer1, peer2));

    StoreBenchmarkResponse response =
        benchmarkService.getStoreBenchmark(
            STORE_A, BenchmarkPeriod.DAYS_90, OWNER_A.toString(), "MERCHANT");

    assertThat(response.available()).isFalse();
    assertThat(response.unavailableReason())
        .isEqualTo(BenchmarkService.REASON_INSUFFICIENT_SECTOR_PEERS);
    assertThat(response.comparisonScope()).isEqualTo(BenchmarkService.SCOPE_OWN_CATEGORY);
    assertThat(response.comparisonCategory()).isEqualTo("Restauration");
    assertThat(response.availableCategories()).containsExactly("Alimentation");
    assertThat(response.sectorStoreCount()).isEqualTo(1);
    assertThat(response.loyaltyRate()).isNull();
    assertThat(response.storeMetrics()).isNull();
    assertThat(response.sectorAverage()).isNull();
    assertThat(response.comparison()).isNull();
    assertThat(response.channelBreakdown()).isEmpty();
    assertThat(response.timeSeries()).isEmpty();
    verify(dailyMetricRepository, never())
        .findByStoreUidInAndMetricDateBetween(anyCollection(), any(), any());
    verify(loyaltyServiceClient, never()).fetchStoreLoyaltyRate(any());
  }

  @Test
  @DisplayName(
      "Should refuse exposing data when probing another category containing fewer than 2 active stores")
  void shouldDisableBenchmarkWhenProbingSingletonOtherCategory() {
    Instant syncedAt = Instant.parse("2026-12-01T10:00:00Z");
    StoreCatalogProjection storeA = activeStore(STORE_A, "Alimentation", OWNER_A, syncedAt);
    StoreCatalogProjection storeB = activeStore(STORE_B, "Alimentation", OWNER_B, syncedAt);
    StoreCatalogProjection soloStore = activeStore(STORE_SOLO, "Restauration", OWNER_B, syncedAt);

    when(storeCatalogRepository.findById(STORE_A)).thenReturn(Optional.of(storeA));
    when(storeCatalogRepository.findByStatusIgnoreCase(StoreCatalogProjection.STATUS_ACTIVE))
        .thenReturn(List.of(storeA, storeB, soloStore));

    StoreBenchmarkResponse response =
        benchmarkService.getStoreBenchmark(
            STORE_A, BenchmarkPeriod.DAYS_90, "Restauration", OWNER_A.toString(), "MERCHANT");

    assertThat(response.available()).isFalse();
    assertThat(response.unavailableReason())
        .isEqualTo(BenchmarkService.REASON_INSUFFICIENT_SECTOR_PEERS);
    assertThat(response.comparisonScope()).isEqualTo(BenchmarkService.SCOPE_OTHER_CATEGORY);
    assertThat(response.comparisonCategory()).isEqualTo("Restauration");
    assertThat(response.sectorStoreCount()).isEqualTo(1);
    assertThat(response.sectorAverage()).isNull();
    verify(dailyMetricRepository, never())
        .findByStoreUidInAndMetricDateBetween(anyCollection(), any(), any());
  }

  @Test
  @DisplayName(
      "Should compute fractional euro values accurately and fall back to default 1€=1pt rate")
  void shouldComputeFractionalEuroValuesAndFallbackToDefaultRate() {
    Instant syncedAt = Instant.parse("2026-12-01T10:00:00Z");
    StoreCatalogProjection storeA = activeStore(STORE_A, "Alimentation", OWNER_A, syncedAt);
    StoreCatalogProjection storeB = activeStore(STORE_B, "Alimentation", OWNER_B, syncedAt);

    when(storeCatalogRepository.findById(STORE_A)).thenReturn(Optional.of(storeA));
    when(storeCatalogRepository.findByStatusIgnoreCase(StoreCatalogProjection.STATUS_ACTIVE))
        .thenReturn(List.of(storeA, storeB));

    List<StorePointsDailyMetric> metrics =
        List.of(
            metric(STORE_A, LocalDate.of(2026, 11, 20), "PHYSICAL_PAYMENT", "10.0", "5.0", 2, 1));
    when(dailyMetricRepository.findByStoreUidInAndMetricDateBetween(anyCollection(), any(), any()))
        .thenReturn(metrics);

    // 1.00 € = 1.5 pts -> 10 pts = 6.67 €, 5 pts = 3.33 €
    when(loyaltyServiceClient.fetchStoreLoyaltyRate(STORE_A))
        .thenReturn(new StoreLoyaltyRateDto(new BigDecimal("1.00"), new BigDecimal("1.5")));
    StoreBenchmarkResponse fractionalResponse =
        benchmarkService.getStoreBenchmark(
            STORE_A, BenchmarkPeriod.DAYS_30, OWNER_A.toString(), "MERCHANT");
    assertThat(fractionalResponse.storeMetrics().pointsEarnedEuroValue())
        .isEqualByComparingTo("6.67");
    assertThat(fractionalResponse.storeMetrics().pointsRedeemedEuroValue())
        .isEqualByComparingTo("3.33");
    assertThat(fractionalResponse.loyaltyRate().euroAmount()).isEqualByComparingTo("1.00");
    assertThat(fractionalResponse.loyaltyRate().pointsReward()).isEqualByComparingTo("1.5");

    // Null/invalid rate from client -> falls back to default 1.00 € = 1.0 pt
    when(loyaltyServiceClient.fetchStoreLoyaltyRate(STORE_A)).thenReturn(null);
    StoreBenchmarkResponse fallbackResponse =
        benchmarkService.getStoreBenchmark(
            STORE_A, BenchmarkPeriod.DAYS_30, OWNER_A.toString(), "MERCHANT");
    assertThat(fallbackResponse.loyaltyRate().euroAmount()).isEqualByComparingTo("1.00");
    assertThat(fallbackResponse.loyaltyRate().pointsReward()).isEqualByComparingTo("1.0");
    assertThat(fallbackResponse.storeMetrics().pointsEarnedEuroValue())
        .isEqualByComparingTo("10.00");
    assertThat(fallbackResponse.storeMetrics().pointsRedeemedEuroValue())
        .isEqualByComparingTo("5.00");
  }

  @Test
  @DisplayName("Should deny access when a MERCHANT requests another merchant's store")
  void shouldDenyAccessToNonOwnerMerchant() {
    StoreCatalogProjection storeA =
        activeStore(STORE_A, "Alimentation", OWNER_A, Instant.parse("2026-12-01T10:00:00Z"));
    when(storeCatalogRepository.findById(STORE_A)).thenReturn(Optional.of(storeA));

    assertThatThrownBy(
            () ->
                benchmarkService.getStoreBenchmark(
                    STORE_A, BenchmarkPeriod.DAYS_90, OWNER_B.toString(), "MERCHANT"))
        .isInstanceOf(StoreAccessDeniedException.class);
  }

  @Test
  @DisplayName("Should throw StoreNotFoundException when store is absent locally and remotely")
  void shouldThrowWhenStoreNotFound() {
    when(storeCatalogRepository.findById(STORE_A)).thenReturn(Optional.empty());
    when(analyticsSyncService.syncSingleStore(STORE_A)).thenReturn(Optional.empty());

    assertThatThrownBy(
            () ->
                benchmarkService.getStoreBenchmark(
                    STORE_A, BenchmarkPeriod.DAYS_90, OWNER_A.toString(), "ADMIN"))
        .isInstanceOf(StoreNotFoundException.class);
  }

  private StoreCatalogProjection activeStore(
      UUID uid, String category, UUID ownerUid, Instant syncedAt) {
    return StoreCatalogProjection.builder()
        .storeUid(uid)
        .category(category)
        .status(StoreCatalogProjection.STATUS_ACTIVE)
        .ownerUid(ownerUid)
        .syncedAt(syncedAt)
        .build();
  }

  private StorePointsDailyMetric metric(
      UUID storeUid,
      LocalDate date,
      String source,
      String earned,
      String redeemed,
      long earnTx,
      long redeemTx) {
    return StorePointsDailyMetric.builder()
        .storeUid(storeUid)
        .metricDate(date)
        .sourceType(source)
        .pointsEarned(new BigDecimal(earned))
        .pointsRedeemed(new BigDecimal(redeemed))
        .earnTxCount(earnTx)
        .redeemTxCount(redeemTx)
        .updatedAt(Instant.now())
        .build();
  }
}
