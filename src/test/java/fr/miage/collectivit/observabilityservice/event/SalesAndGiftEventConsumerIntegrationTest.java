package fr.miage.collectivit.observabilityservice.event;

import static org.assertj.core.api.Assertions.assertThat;

import fr.miage.collectivit.observabilityservice.entity.StoreGiftRedemptionDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StoreRevenueDailyMetric;
import fr.miage.collectivit.observabilityservice.repository.ProcessedObservabilityEventRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreGiftRedemptionDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreRevenueDailyMetricRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
@DisplayName("SalesRevenue & GiftRedemption Kafka Consumers Integration Tests (SLE-62)")
class SalesAndGiftEventConsumerIntegrationTest {

  private static final UUID STORE_A = UUID.fromString("aaaaaaaa-1111-1111-1111-111111111111");
  private static final UUID STORE_B = UUID.fromString("bbbbbbbb-2222-2222-2222-222222222222");
  private static final UUID GIFT_1 = UUID.fromString("11111111-aaaa-1111-1111-111111111111");

  @Autowired private SalesRevenueEventConsumer salesRevenueEventConsumer;
  @Autowired private GiftRedemptionEventConsumer giftRedemptionEventConsumer;
  @Autowired private StoreRevenueDailyMetricRepository revenueRepository;
  @Autowired private StoreGiftRedemptionDailyMetricRepository giftRepository;
  @Autowired private ProcessedObservabilityEventRepository processedEventRepository;

  @BeforeEach
  void cleanUp() {
    revenueRepository.deleteAll();
    giftRepository.deleteAll();
    processedEventRepository.deleteAll();
  }

  @Test
  @DisplayName("Aggregates OrderPaid and PhysicalPayment events idempotently per store and channel")
  void shouldConsumeSalesRevenueEventsIdempotently() {
    Instant ts = Instant.parse("2026-12-08T10:00:00Z");
    LocalDate date = LocalDate.of(2026, 12, 8);

    OrderPaidEvent order1 =
        new OrderPaidEvent(
            "CMD-100",
            new BigDecimal("75.00"),
            List.of(
                new OrderPaidEvent.StoreBreakdown(STORE_A, "Boulangerie", new BigDecimal("25.00")),
                new OrderPaidEvent.StoreBreakdown(STORE_B, "Fromagerie", new BigDecimal("50.00"))),
            ts);
    PhysicalPaymentEvent phys1 =
        new PhysicalPaymentEvent("PHYS-200", STORE_A, new BigDecimal("15.50"), ts);

    salesRevenueEventConsumer.onOrderPaidBatch(List.of(order1, order1));
    salesRevenueEventConsumer.onPhysicalPaymentBatch(List.of(phys1, phys1));

    StoreRevenueDailyMetric storeACc =
        revenueRepository
            .findByStoreUidAndMetricDateAndChannel(
                STORE_A, date, StoreRevenueDailyMetric.CHANNEL_CLICK_AND_COLLECT)
            .orElseThrow();
    assertThat(storeACc.getRevenueEur()).isEqualByComparingTo("25.00");
    assertThat(storeACc.getTxCount()).isEqualTo(1);

    StoreRevenueDailyMetric storeAPhys =
        revenueRepository
            .findByStoreUidAndMetricDateAndChannel(
                STORE_A, date, StoreRevenueDailyMetric.CHANNEL_PHYSICAL)
            .orElseThrow();
    assertThat(storeAPhys.getRevenueEur()).isEqualByComparingTo("15.50");
    assertThat(storeAPhys.getTxCount()).isEqualTo(1);

    StoreRevenueDailyMetric storeBCc =
        revenueRepository
            .findByStoreUidAndMetricDateAndChannel(
                STORE_B, date, StoreRevenueDailyMetric.CHANNEL_CLICK_AND_COLLECT)
            .orElseThrow();
    assertThat(storeBCc.getRevenueEur()).isEqualByComparingTo("50.00");
  }

  @Test
  @DisplayName("Aggregates GiftRedeemedEvent batches idempotently into daily gift metrics")
  void shouldConsumeGiftRedemptionEventsIdempotently() {
    Instant ts = Instant.parse("2026-12-08T11:30:00Z");
    LocalDate date = LocalDate.of(2026, 12, 8);

    GiftRedeemedEvent evt1 =
        new GiftRedeemedEvent(
            "GIFT-TX-1:" + GIFT_1,
            STORE_A,
            GIFT_1,
            "Croissant offert",
            2,
            30,
            60,
            new BigDecimal("3.00"),
            new BigDecimal("6.00"),
            "PHYSICAL_GIFT",
            ts);
    GiftRedeemedEvent evt2 =
        new GiftRedeemedEvent(
            "GIFT-TX-2:" + GIFT_1,
            STORE_A,
            GIFT_1,
            "Croissant offert",
            1,
            30,
            30,
            new BigDecimal("3.00"),
            new BigDecimal("3.00"),
            "CLICK_AND_COLLECT_GIFT",
            ts);

    giftRedemptionEventConsumer.onGiftRedeemedBatch(List.of(evt1, evt1, evt2));

    StoreGiftRedemptionDailyMetric metric =
        giftRepository
            .findByStoreUidAndMetricDateAndGiftUid(STORE_A, date, GIFT_1)
            .orElseThrow();
    assertThat(metric.getGiftName()).isEqualTo("Croissant offert");
    assertThat(metric.getQuantityRedeemed()).isEqualTo(3);
    assertThat(metric.getPointsCostTotal()).isEqualTo(90);
    assertThat(metric.getMarketValueEur()).isEqualByComparingTo("9.00");
  }
}

