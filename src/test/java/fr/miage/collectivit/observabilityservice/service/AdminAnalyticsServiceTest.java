package fr.miage.collectivit.observabilityservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import fr.miage.collectivit.observabilityservice.dto.AdminDecisionSupportResponse;
import fr.miage.collectivit.observabilityservice.dto.AdminEconomicImpactResponse;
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
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("AdminAnalyticsService Tests (SLE-64 & SLE-65)")
class AdminAnalyticsServiceTest {

  private static final UUID STORE_1 = UUID.fromString("11111111-1111-1111-1111-111111111111");
  private static final UUID GIFT_1 = UUID.fromString("a1111111-1111-1111-1111-111111111101");

  @Mock private StoreCatalogProjectionRepository storeCatalogRepository;
  @Mock private StoreRevenueDailyMetricRepository revenueRepository;
  @Mock private StoreGiftRedemptionDailyMetricRepository giftRepository;
  @Mock private StorePointsDailyMetricRepository pointsRepository;
  @Mock private MobilityBenefitDailyMetricRepository mobilityRepository;
  @Mock private StoreVfpSegmentDailyMetricRepository vfpSegmentRepository;
  @Mock private StoreProductDailyMetricRepository productRepository;

  private AdminAnalyticsService service;

  @BeforeEach
  void setUp() {
    AdminAnalyticsHelper helper = new AdminAnalyticsHelper(storeCatalogRepository);
    AdminEconomicImpactService economicService =
        new AdminEconomicImpactService(
            helper, revenueRepository, giftRepository, mobilityRepository, vfpSegmentRepository);
    AdminDecisionSupportService decisionService =
        new AdminDecisionSupportService(
            helper, revenueRepository, giftRepository, pointsRepository, productRepository);
    service = new AdminAnalyticsService(economicService, decisionService);
  }

  @Test
  @DisplayName(
      "Should compute economic impact ROI, mobility correlation, and VFP filtering (SLE-64)")
  void shouldComputeEconomicImpactWithVfpFilter() {
    LocalDate day = LocalDate.of(2026, 12, 10);
    when(storeCatalogRepository.findAll())
        .thenReturn(
            List.of(
                StoreCatalogProjection.builder()
                    .storeUid(STORE_1)
                    .storeName("Boulangerie Le Moulin Doré")
                    .category("Boulangerie")
                    .status("ACTIVE")
                    .syncedAt(Instant.now())
                    .build()));

    when(vfpSegmentRepository.findByMetricDateBetween(day, day))
        .thenReturn(
            List.of(
                StoreVfpSegmentDailyMetric.builder()
                    .storeUid(STORE_1)
                    .metricDate(day)
                    .vfpStatus("VFP")
                    .channel("CLICK_AND_COLLECT")
                    .revenueEur(new BigDecimal("200.00"))
                    .txCount(10)
                    .updatedAt(Instant.now())
                    .build(),
                StoreVfpSegmentDailyMetric.builder()
                    .storeUid(STORE_1)
                    .metricDate(day)
                    .vfpStatus("STANDARD")
                    .channel("PHYSICAL")
                    .revenueEur(new BigDecimal("300.00"))
                    .txCount(20)
                    .updatedAt(Instant.now())
                    .build()));

    when(mobilityRepository.findByMetricDateBetween(day, day))
        .thenReturn(
            List.of(
                MobilityBenefitDailyMetric.builder()
                    .metricDate(day)
                    .benefitType("PARKING")
                    .usageCount(10)
                    .unitCostEur(new BigDecimal("2.50"))
                    .totalCostEur(new BigDecimal("25.00"))
                    .updatedAt(Instant.now())
                    .build()));

    when(giftRepository.findByMetricDateBetween(day, day))
        .thenReturn(
            List.of(
                StoreGiftRedemptionDailyMetric.builder()
                    .storeUid(STORE_1)
                    .metricDate(day)
                    .giftUid(GIFT_1)
                    .giftName("Croissant")
                    .quantityRedeemed(5)
                    .pointsCostTotal(50)
                    .marketValueEur(new BigDecimal("7.50"))
                    .updatedAt(Instant.now())
                    .build()));

    AdminEconomicImpactResponse all = service.getEconomicImpact(day, day, "ALL", "ALL");
    assertThat(all.summary().totalRevenueEur()).isEqualByComparingTo("500.00");
    assertThat(all.summary().mobilityCostEur()).isEqualByComparingTo("25.00");
    assertThat(all.summary().municipalityRoiMultiplier()).isEqualByComparingTo("20.00");
    assertThat(all.summary().partnerCostEur()).isEqualByComparingTo("7.50");
    assertThat(all.vfpDynamics().vfpSharePercent()).isEqualByComparingTo("40.0");

    AdminEconomicImpactResponse vfpOnly = service.getEconomicImpact(day, day, "ALL", "VFP");
    assertThat(vfpOnly.summary().totalRevenueEur()).isEqualByComparingTo("200.00");
    assertThat(vfpOnly.summary().totalTransactions()).isEqualTo(10);
  }

  @Test
  @DisplayName(
      "Should compute decision support C&C vs Physical, top products, gifts, and merchants (SLE-65)")
  void shouldComputeDecisionSupport() {
    LocalDate day = LocalDate.of(2026, 12, 10);
    when(storeCatalogRepository.findAll())
        .thenReturn(
            List.of(
                StoreCatalogProjection.builder()
                    .storeUid(STORE_1)
                    .storeName("Boulangerie Le Moulin Doré")
                    .category("Boulangerie")
                    .status("ACTIVE")
                    .syncedAt(Instant.now())
                    .build()));

    when(revenueRepository.findByMetricDateBetween(day, day))
        .thenReturn(
            List.of(
                StoreRevenueDailyMetric.builder()
                    .storeUid(STORE_1)
                    .metricDate(day)
                    .channel("CLICK_AND_COLLECT")
                    .revenueEur(new BigDecimal("120.00"))
                    .txCount(6)
                    .updatedAt(Instant.now())
                    .build(),
                StoreRevenueDailyMetric.builder()
                    .storeUid(STORE_1)
                    .metricDate(day)
                    .channel("PHYSICAL")
                    .revenueEur(new BigDecimal("180.00"))
                    .txCount(9)
                    .updatedAt(Instant.now())
                    .build()));

    when(giftRepository.findByMetricDateBetween(day, day))
        .thenReturn(
            List.of(
                StoreGiftRedemptionDailyMetric.builder()
                    .storeUid(STORE_1)
                    .metricDate(day)
                    .giftUid(GIFT_1)
                    .giftName("Croissant")
                    .quantityRedeemed(4)
                    .pointsCostTotal(40)
                    .marketValueEur(new BigDecimal("6.00"))
                    .updatedAt(Instant.now())
                    .build()));

    when(pointsRepository.findByMetricDateBetween(day, day))
        .thenReturn(
            List.of(
                StorePointsDailyMetric.builder()
                    .storeUid(STORE_1)
                    .metricDate(day)
                    .sourceType("CLICK_AND_COLLECT")
                    .pointsEarned(new BigDecimal("120.0"))
                    .pointsRedeemed(new BigDecimal("40.0"))
                    .earnTxCount(6)
                    .redeemTxCount(4)
                    .updatedAt(Instant.now())
                    .build()));

    when(productRepository.findByMetricDateBetween(day, day))
        .thenReturn(
            List.of(
                StoreProductDailyMetric.builder()
                    .storeUid(STORE_1)
                    .metricDate(day)
                    .productName("Baguette Tradition")
                    .quantitySold(50)
                    .revenueEur(new BigDecimal("65.00"))
                    .updatedAt(Instant.now())
                    .build()));

    AdminDecisionSupportResponse res = service.getDecisionSupport(day, day, "ALL");
    assertThat(res.channelSummary().clickAndCollectSharePercent()).isEqualByComparingTo("40.0");
    assertThat(res.channelSummary().physicalSharePercent()).isEqualByComparingTo("60.0");
    assertThat(res.topProducts()).hasSize(1);
    assertThat(res.topProducts().get(0).storeName()).isEqualTo("Boulangerie Le Moulin Doré");
    assertThat(res.topGifts()).hasSize(1);
    assertThat(res.topMerchants()).hasSize(1);
    assertThat(res.topMerchants().get(0).pointsEarned()).isEqualByComparingTo("120.0");
  }
}
