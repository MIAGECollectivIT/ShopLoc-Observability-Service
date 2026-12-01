package fr.miage.collectivit.observabilityservice.event;

import fr.miage.collectivit.observabilityservice.entity.ProcessedLoyaltyEvent;
import fr.miage.collectivit.observabilityservice.entity.StorePointsDailyMetric;
import fr.miage.collectivit.observabilityservice.repository.ProcessedLoyaltyEventRepository;
import fr.miage.collectivit.observabilityservice.repository.StorePointsDailyMetricRepository;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Kafka consumer updating anonymized daily loyalty metrics in real time with strict idempotency and
 * high-throughput batch processing (SLE-63 / SLE-312).
 */
@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.LawOfDemeter")
public class LoyaltyPointsEventConsumer {

  private static final String TYPE_EARN = "EARN";
  private static final String TYPE_REDEEM = "REDEEM";
  private static final String DEFAULT_SOURCE = "UNKNOWN";

  private final ProcessedLoyaltyEventRepository processedEventRepository;
  private final StorePointsDailyMetricRepository dailyMetricRepository;

  @KafkaListener(
      topics = "${application.kafka.topics.loyalty-points-events:shoploc.loyalty.points-events}",
      groupId = "${spring.kafka.consumer.group-id:observability-service-group}",
      containerFactory = "kafkaListenerContainerFactory")
  @Transactional
  public void onLoyaltyPointsMovementBatch(List<LoyaltyPointsMovementEvent> events) {
    if (events == null || events.isEmpty()) {
      return;
    }

    List<LoyaltyPointsMovementEvent> validEvents = filterValidUniqueEvents(events);
    if (validEvents.isEmpty()) {
      return;
    }

    Set<String> alreadyProcessed = findAlreadyProcessedRefs(validEvents);
    List<LoyaltyPointsMovementEvent> newEvents =
        validEvents.stream()
            .filter(e -> !alreadyProcessed.contains(e.transactionReference().trim()))
            .toList();
    if (newEvents.isEmpty()) {
      return;
    }

    Instant now = Instant.now();
    persistProcessedEvents(newEvents, now);
    applyBatchToDailyMetrics(newEvents, now);

    if (log.isInfoEnabled()) {
      log.info(
          "Consumed {} anonymized loyalty points events from Kafka into observability-db.",
          newEvents.size());
    }
  }

  @Transactional
  public void onLoyaltyPointsMovement(LoyaltyPointsMovementEvent event) {
    if (!isValidEvent(event)) {
      return;
    }

    String txRef = event.transactionReference().trim();
    if (processedEventRepository.existsById(txRef)) {
      return;
    }

    try {
      processedEventRepository.saveAndFlush(new ProcessedLoyaltyEvent(txRef, Instant.now()));
    } catch (DataIntegrityViolationException ex) {
      if (log.isDebugEnabled()) {
        log.debug("Concurrent duplicate loyalty movement event {}, skipping", txRef);
      }
      return;
    }

    applyBatchToDailyMetrics(List.of(event), Instant.now());
  }

  private List<LoyaltyPointsMovementEvent> filterValidUniqueEvents(
      List<LoyaltyPointsMovementEvent> events) {
    Set<String> seenInBatch = new HashSet<>();
    List<LoyaltyPointsMovementEvent> valid = new ArrayList<>(events.size());
    for (LoyaltyPointsMovementEvent event : events) {
      if (isValidEvent(event) && seenInBatch.add(event.transactionReference().trim())) {
        valid.add(event);
      }
    }
    return valid;
  }

  private Set<String> findAlreadyProcessedRefs(List<LoyaltyPointsMovementEvent> validEvents) {
    List<String> refs = validEvents.stream().map(e -> e.transactionReference().trim()).toList();
    Set<String> existing = new HashSet<>();
    for (ProcessedLoyaltyEvent entity : processedEventRepository.findAllById(refs)) {
      existing.add(entity.getTransactionReference());
    }
    return existing;
  }

  private void persistProcessedEvents(List<LoyaltyPointsMovementEvent> newEvents, Instant now) {
    List<ProcessedLoyaltyEvent> records =
        newEvents.stream()
            .map(e -> new ProcessedLoyaltyEvent(e.transactionReference().trim(), now))
            .toList();
    processedEventRepository.saveAllAndFlush(records);
  }

  private void applyBatchToDailyMetrics(List<LoyaltyPointsMovementEvent> newEvents, Instant now) {
    Map<MetricKey, StorePointsDailyMetric> cache = new HashMap<>();
    for (LoyaltyPointsMovementEvent event : newEvents) {
      Instant occurredAt = event.occurredAt() != null ? event.occurredAt() : now;
      LocalDate metricDate = occurredAt.atOffset(ZoneOffset.UTC).toLocalDate();
      String sourceType = normalizeSourceType(event.sourceType());
      MetricKey key = createMetricKey(event.storeUid(), metricDate, sourceType);

      StorePointsDailyMetric metric = cache.computeIfAbsent(key, k -> findOrInitMetric(k, now));
      incrementMetric(metric, event, now);
    }
    dailyMetricRepository.saveAll(cache.values());
  }

  private StorePointsDailyMetric findOrInitMetric(MetricKey key, Instant now) {
    return dailyMetricRepository
        .findByStoreUidAndMetricDateAndSourceType(
            key.storeUid(), key.metricDate(), key.sourceType())
        .orElseGet(
            () ->
                StorePointsDailyMetric.builder()
                    .storeUid(key.storeUid())
                    .metricDate(key.metricDate())
                    .sourceType(key.sourceType())
                    .pointsEarned(BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP))
                    .pointsRedeemed(BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP))
                    .earnTxCount(0L)
                    .redeemTxCount(0L)
                    .updatedAt(now)
                    .build());
  }

  private void incrementMetric(
      StorePointsDailyMetric metric, LoyaltyPointsMovementEvent event, Instant now) {
    if (TYPE_EARN.equalsIgnoreCase(event.movementType())) {
      metric.setPointsEarned(
          metric.getPointsEarned().add(event.points()).setScale(1, RoundingMode.HALF_UP));
      metric.setEarnTxCount(metric.getEarnTxCount() + 1L);
      metric.setUpdatedAt(now);
    } else if (TYPE_REDEEM.equalsIgnoreCase(event.movementType())) {
      metric.setPointsRedeemed(
          metric.getPointsRedeemed().add(event.points()).setScale(1, RoundingMode.HALF_UP));
      metric.setRedeemTxCount(metric.getRedeemTxCount() + 1L);
      metric.setUpdatedAt(now);
    }
  }

  private MetricKey createMetricKey(UUID storeUid, LocalDate metricDate, String sourceType) {
    return new MetricKey(storeUid, metricDate, sourceType);
  }

  private String normalizeSourceType(String raw) {
    return raw != null && !raw.isBlank() ? raw.trim() : DEFAULT_SOURCE;
  }

  private boolean isValidEvent(LoyaltyPointsMovementEvent event) {
    return event != null
        && event.transactionReference() != null
        && !event.transactionReference().isBlank()
        && event.storeUid() != null
        && event.points() != null
        && event.points().compareTo(BigDecimal.ZERO) > 0
        && event.movementType() != null;
  }

  private record MetricKey(UUID storeUid, LocalDate metricDate, String sourceType) {}
}
