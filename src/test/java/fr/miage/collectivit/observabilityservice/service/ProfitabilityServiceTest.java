package fr.miage.collectivit.observabilityservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import fr.miage.collectivit.observabilityservice.dto.ProfitabilityPeriod;
import fr.miage.collectivit.observabilityservice.dto.StoreProfitabilityResponse;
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

@DisplayName("ProfitabilityService Unit Tests (SLE-62 / SLE-332)")
class ProfitabilityServiceTest {

  private static final UUID STORE_UID = UUID.fromString("aaaaaaaa-1111-1111-1111-111111111111");
  private static final UUID OWNER_UID = UUID.fromString("11111111-1111-1111-1111-111111111111");
  private static final UUID OTHER_OWNER = UUID.fromString("22222222-2222-2222-2222-222222222222");
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-12-08T12:00:00Z"), ZoneOffset.UTC);

  private StoreCatalogProjectionRepository storeCatalogRepository;
  private StoreRevenueDailyMetricRepository revenueRepository;
  private StorePointsDailyMetricRepository pointsRepository;
  private StoreGiftRedemptionDailyMetricRepository giftRepository;
  private AnalyticsSyncService analyticsSyncService;
  private ProfitabilityService profitabilityService;

  @BeforeEach
  void setUp() {
    storeCatalogRepository = mock(StoreCatalogProjectionRepository.class);
    revenueRepository = mock(StoreRevenueDailyMetricRepository.class);
    pointsRepository = mock(StorePointsDailyMetricRepository.class);
    giftRepository = mock(StoreGiftRedemptionDailyMetricRepository.class);
    analyticsSyncService = mock(AnalyticsSyncService.class);
    profitabilityService =
        new ProfitabilityService(
            storeCatalogRepository,
            revenueRepository,
            pointsRepository,
            giftRepository,
            analyticsSyncService,
            FIXED_CLOCK);

    StoreCatalogProjection store =
        StoreCatalogProjection.builder()
            .storeUid(STORE_UID)
            .category("Boulangerie")
            .status(StoreCatalogProjection.STATUS_ACTIVE)
            .ownerUid(OWNER_UID)
            .syncedAt(Instant.now(FIXED_CLOCK))
            .build();
    when(storeCatalogRepository.findById(STORE_UID)).thenReturn(Optional.of(store));
  }

  @Test
  @DisplayName("Consolidates revenue, points, top gifts and time series from local read-models")
  void shouldComputeProfitabilityFromLocalMetrics() {
    LocalDate to = LocalDate.of(2026, 12, 8);
    LocalDate from = to.minusDays(29);
    UUID giftCoffee = UUID.randomUUID();
    UUID giftTote = UUID.randomUUID();

    when(revenueRepository.findByStoreUidAndMetricDateBetween(STORE_UID, from, to))
        .thenReturn(
            List.of(
                StoreRevenueDailyMetric.builder()
                    .storeUid(STORE_UID)
                    .metricDate(to)
                    .channel(StoreRevenueDailyMetric.CHANNEL_CLICK_AND_COLLECT)
                    .revenueEur(new BigDecimal("120.50"))
                    .txCount(4)
                    .build(),
                StoreRevenueDailyMetric.builder()
                    .storeUid(STORE_UID)
                    .metricDate(to.minusDays(1))
                    .channel(StoreRevenueDailyMetric.CHANNEL_PHYSICAL)
                    .revenueEur(new BigDecimal("80.00"))
                    .txCount(3)
                    .build()));

    when(pointsRepository.findByStoreUidInAndMetricDateBetween(List.of(STORE_UID), from, to))
        .thenReturn(
            List.of(
                StorePointsDailyMetric.builder()
                    .storeUid(STORE_UID)
                    .metricDate(to)
                    .sourceType("ORDER_PAID")
                    .pointsEarned(new BigDecimal("250.0"))
                    .pointsRedeemed(new BigDecimal("100.0"))
                    .earnTxCount(5)
                    .redeemTxCount(2)
                    .build()));

    when(giftRepository.findByStoreUidAndMetricDateBetween(STORE_UID, from, to))
        .thenReturn(
            List.of(
                StoreGiftRedemptionDailyMetric.builder()
                    .storeUid(STORE_UID)
                    .metricDate(to)
                    .giftUid(giftTote)
                    .giftName("Tote bag")
                    .quantityRedeemed(1)
                    .pointsCostTotal(100)
                    .marketValueEur(new BigDecimal("10.00"))
                    .build(),
                StoreGiftRedemptionDailyMetric.builder()
                    .storeUid(STORE_UID)
                    .metricDate(to)
                    .giftUid(giftCoffee)
                    .giftName("Café offert")
                    .quantityRedeemed(3)
                    .pointsCostTotal(150)
                    .marketValueEur(new BigDecimal("15.00"))
                    .build()));

    StoreProfitabilityResponse res =
        profitabilityService.getStoreProfitability(
            STORE_UID, ProfitabilityPeriod.MONTH, OWNER_UID.toString(), "MERCHANT");

    assertThat(res.period()).isEqualTo("month");
    assertThat(res.fromDate()).isEqualTo(from);
    assertThat(res.toDate()).isEqualTo(to);

    assertThat(res.revenue().totalRevenueEur()).isEqualByComparingTo("200.50");
    assertThat(res.revenue().clickAndCollectRevenueEur()).isEqualByComparingTo("120.50");
    assertThat(res.revenue().physicalRevenueEur()).isEqualByComparingTo("80.00");
    assertThat(res.revenue().totalTransactions()).isEqualTo(7);

    assertThat(res.points().pointsEarned()).isEqualByComparingTo("250.0");
    assertThat(res.points().pointsRedeemed()).isEqualByComparingTo("100.0");
    assertThat(res.points().netPointsBalance()).isEqualByComparingTo("150.0");

    assertThat(res.gifts().totalGiftsRedeemed()).isEqualTo(4);
    assertThat(res.gifts().totalMarketValueEur()).isEqualByComparingTo("25.00");
    assertThat(res.gifts().topGifts()).hasSize(2);
    assertThat(res.gifts().topGifts().get(0).giftName()).isEqualTo("Café offert");
    assertThat(res.gifts().topGifts().get(0).unitMarketValueEur()).isEqualByComparingTo("5.00");

    assertThat(res.timeSeries()).hasSize(30);
    verifyNoInteractions(analyticsSyncService);
  }

  @Test
  @DisplayName("Denies access to non-owner merchant")
  void shouldDenyNonOwnerMerchant() {
    assertThatThrownBy(
            () ->
                profitabilityService.getStoreProfitability(
                    STORE_UID, ProfitabilityPeriod.QUARTER, OTHER_OWNER.toString(), "MERCHANT"))
        .isInstanceOf(StoreAccessDeniedException.class);
  }

  @Test
  @DisplayName("Allows ADMIN regardless of store ownership")
  void shouldAllowAdmin() {
    LocalDate to = LocalDate.of(2026, 12, 8);
    LocalDate from = to.minusDays(364);
    when(revenueRepository.findByStoreUidAndMetricDateBetween(STORE_UID, from, to))
        .thenReturn(List.of());
    when(pointsRepository.findByStoreUidInAndMetricDateBetween(List.of(STORE_UID), from, to))
        .thenReturn(List.of());
    when(giftRepository.findByStoreUidAndMetricDateBetween(STORE_UID, from, to))
        .thenReturn(List.of());

    StoreProfitabilityResponse res =
        profitabilityService.getStoreProfitability(
            STORE_UID, ProfitabilityPeriod.YEAR, OTHER_OWNER.toString(), "ADMIN");

    assertThat(res.period()).isEqualTo("year");
    assertThat(res.timeSeries()).hasSize(365);
  }

  @Test
  @DisplayName("Throws StoreNotFoundException when store is unknown even after catalog sync")
  void shouldThrowWhenStoreUnknown() {
    UUID unknown = UUID.randomUUID();
    when(storeCatalogRepository.findById(unknown)).thenReturn(Optional.empty());

    assertThatThrownBy(
            () ->
                profitabilityService.getStoreProfitability(
                    unknown, ProfitabilityPeriod.MONTH, OWNER_UID.toString(), "ADMIN"))
        .isInstanceOf(StoreNotFoundException.class);
  }
}

