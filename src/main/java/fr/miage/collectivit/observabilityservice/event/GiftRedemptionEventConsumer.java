package fr.miage.collectivit.observabilityservice.event;

import fr.miage.collectivit.observabilityservice.entity.ProcessedObservabilityEvent;
import fr.miage.collectivit.observabilityservice.entity.StoreGiftRedemptionDailyMetric;
import fr.miage.collectivit.observabilityservice.repository.ProcessedObservabilityEventRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreGiftRedemptionDailyMetricRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Kafka consumer updating anonymized daily gift redemption aggregates in real time from Loyalty
 * Service (SLE-62).
 */
@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings({"PMD.LawOfDemeter", "PMD.AvoidInstantiatingObjectsInLoops"})
public class GiftRedemptionEventConsumer {

  private static final String EVENT_TYPE_GIFT_REDEEMED = "GIFT_REDEEMED";

  private final ProcessedObservabilityEventRepository processedEventRepository;
  private final StoreGiftRedemptionDailyMetricRepository giftMetricRepository;

  @KafkaListener(
      topics =
          "${application.kafka.topics.loyalty-gift-redemptions:shoploc.loyalty.gift-redemptions}",
      groupId = "${spring.kafka.consumer.group-id:observability-service-group}",
      containerFactory = "giftRedemptionListenerContainerFactory")
  @Transactional
  public void onGiftRedeemedBatch(List<GiftRedeemedEvent> events) {
    if (events == null || events.isEmpty()) {
      return;
    }

    List<GiftRedeemedEvent> uniqueEvents = extractUniqueValidEvents(events);
    if (uniqueEvents.isEmpty()) {
      return;
    }

    Set<String> alreadyProcessed =
        processedEventRepository.findExistingKeys(
            uniqueEvents.stream().map(GiftRedemptionEventConsumer::buildEventKey).toList());
    List<GiftRedeemedEvent> newEvents =
        uniqueEvents.stream()
            .filter(e -> !alreadyProcessed.contains(buildEventKey(e)))
            .toList();
    if (newEvents.isEmpty()) {
      return;
    }

    applyBatchToMetrics(newEvents, Instant.now());

    if (log.isInfoEnabled()) {
      log.info(
          "Consumed {} anonymized gift redemption events from Kafka into observability-db.",
          newEvents.size());
    }
  }

  private List<GiftRedeemedEvent> extractUniqueValidEvents(List<GiftRedeemedEvent> events) {
    Set<String> seenKeys = new HashSet<>();
    List<GiftRedeemedEvent> uniqueEvents = new ArrayList<>();
    for (GiftRedeemedEvent event : events) {
      if (isValidEvent(event) && seenKeys.add(buildEventKey(event))) {
        uniqueEvents.add(event);
      }
    }
    return uniqueEvents;
  }

  private void applyBatchToMetrics(List<GiftRedeemedEvent> newEvents, Instant now) {
    List<ProcessedObservabilityEvent> logs =
        newEvents.stream()
            .map(
                e ->
                    new ProcessedObservabilityEvent(
                        buildEventKey(e), EVENT_TYPE_GIFT_REDEEMED, now))
            .toList();
    processedEventRepository.saveAll(logs);

    Map<MetricKey, StoreGiftRedemptionDailyMetric> cache = new HashMap<>();
    for (GiftRedeemedEvent event : newEvents) {
      LocalDate metricDate =
          LocalDate.ofInstant(
              event.occurredAt() != null ? event.occurredAt() : now, ZoneOffset.UTC);
      MetricKey key = new MetricKey(event.storeUid(), metricDate, event.giftUid());
      StoreGiftRedemptionDailyMetric metric =
          cache.computeIfAbsent(key, k -> findOrCreateMetric(k, event.giftName(), now));
      updateMetricFromEvent(metric, event, now);
    }
    giftMetricRepository.saveAll(cache.values());
  }

  private static void updateMetricFromEvent(
      StoreGiftRedemptionDailyMetric metric, GiftRedeemedEvent event, Instant now) {
    if (event.giftName() != null && !event.giftName().isBlank()) {
      metric.setGiftName(event.giftName().trim());
    }
    metric.setQuantityRedeemed(metric.getQuantityRedeemed() + event.quantity());
    metric.setPointsCostTotal(metric.getPointsCostTotal() + Math.max(0, event.totalPointsCost()));
    BigDecimal marketVal =
        event.totalMarketValueEur() != null
            ? event.totalMarketValueEur().setScale(2, RoundingMode.HALF_UP)
            : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    metric.setMarketValueEur(metric.getMarketValueEur().add(marketVal));
    metric.setUpdatedAt(now);
  }

  private StoreGiftRedemptionDailyMetric findOrCreateMetric(
      MetricKey key, String giftName, Instant now) {
    return giftMetricRepository
        .findByStoreUidAndMetricDateAndGiftUid(key.storeUid(), key.metricDate(), key.giftUid())
        .orElseGet(
            () ->
                StoreGiftRedemptionDailyMetric.builder()
                    .storeUid(key.storeUid())
                    .metricDate(key.metricDate())
                    .giftUid(key.giftUid())
                    .giftName(
                        giftName != null && !giftName.isBlank() ? giftName.trim() : "Cadeau")
                    .quantityRedeemed(0L)
                    .pointsCostTotal(0L)
                    .marketValueEur(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                    .updatedAt(now)
                    .build());
  }

  private static boolean isValidEvent(GiftRedeemedEvent event) {
    return event != null
        && event.transactionReference() != null
        && !event.transactionReference().isBlank()
        && event.storeUid() != null
        && event.giftUid() != null
        && event.quantity() > 0;
  }

  private static String buildEventKey(GiftRedeemedEvent event) {
    return EVENT_TYPE_GIFT_REDEEMED + ":" + event.transactionReference().trim();
  }

  private record MetricKey(UUID storeUid, LocalDate metricDate, UUID giftUid) {}
}
