package fr.miage.collectivit.observabilityservice.event;

import static org.assertj.core.api.Assertions.assertThat;

import fr.miage.collectivit.observabilityservice.entity.StorePointsDailyMetric;
import fr.miage.collectivit.observabilityservice.repository.ProcessedLoyaltyEventRepository;
import fr.miage.collectivit.observabilityservice.repository.StorePointsDailyMetricRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
@DisplayName("LoyaltyPointsEventConsumer Integration Tests (SLE-63 / SLE-312)")
class LoyaltyPointsEventConsumerIntegrationTest {

  private static final UUID STORE_UID = UUID.fromString("1fd167dd-5329-4fc5-a089-2c41899e9de2");

  @Autowired private LoyaltyPointsEventConsumer consumer;
  @Autowired private StorePointsDailyMetricRepository dailyMetricRepository;
  @Autowired private ProcessedLoyaltyEventRepository processedEventRepository;

  @BeforeEach
  void cleanUp() {
    dailyMetricRepository.deleteAll();
    processedEventRepository.deleteAll();
  }

  @Test
  @DisplayName("Should aggregate EARN and REDEEM events idempotently into daily metrics")
  void shouldConsumeAndDeduplicateEvents() {
    Instant ts = Instant.parse("2026-11-28T10:15:00Z");

    LoyaltyPointsMovementEvent earn1 =
        new LoyaltyPointsMovementEvent(
            "TX-EVT-001", STORE_UID, "EARN", new BigDecimal("25.5"), "PHYSICAL_PAYMENT", ts);
    LoyaltyPointsMovementEvent earn2 =
        new LoyaltyPointsMovementEvent(
            "TX-EVT-002", STORE_UID, "EARN", new BigDecimal("14.5"), "PHYSICAL_PAYMENT", ts);
    LoyaltyPointsMovementEvent redeem1 =
        new LoyaltyPointsMovementEvent(
            "TX-EVT-003", STORE_UID, "REDEEM", new BigDecimal("10.0"), "PHYSICAL_GIFT", ts);

    consumer.onLoyaltyPointsMovement(earn1);
    // Duplicate redelivery must be ignored
    consumer.onLoyaltyPointsMovement(earn1);
    consumer.onLoyaltyPointsMovement(earn2);
    consumer.onLoyaltyPointsMovement(redeem1);

    StorePointsDailyMetric physicalMetric =
        dailyMetricRepository
            .findByStoreUidAndMetricDateAndSourceType(
                STORE_UID, LocalDate.of(2026, 11, 28), "PHYSICAL_PAYMENT")
            .orElseThrow();
    assertThat(physicalMetric.getPointsEarned()).isEqualByComparingTo("40.0");
    assertThat(physicalMetric.getEarnTxCount()).isEqualTo(2L);

    StorePointsDailyMetric giftMetric =
        dailyMetricRepository
            .findByStoreUidAndMetricDateAndSourceType(
                STORE_UID, LocalDate.of(2026, 11, 28), "PHYSICAL_GIFT")
            .orElseThrow();
    assertThat(giftMetric.getPointsRedeemed()).isEqualByComparingTo("10.0");
    assertThat(giftMetric.getRedeemTxCount()).isEqualTo(1L);
  }
}
