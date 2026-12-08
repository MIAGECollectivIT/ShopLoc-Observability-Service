package fr.miage.collectivit.observabilityservice.event;

import fr.miage.collectivit.observabilityservice.entity.ProcessedObservabilityEvent;
import fr.miage.collectivit.observabilityservice.entity.StoreRevenueDailyMetric;
import fr.miage.collectivit.observabilityservice.repository.ProcessedObservabilityEventRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreRevenueDailyMetricRepository;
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
 * Kafka consumer updating anonymized daily store revenue aggregates in real time from Sales
 * Service Click & Collect and physical payment events (SLE-62).
 */
@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings({"PMD.LawOfDemeter", "PMD.AvoidInstantiatingObjectsInLoops"})
public class SalesRevenueEventConsumer {

  private static final String EVENT_TYPE_ORDER_PAID = "ORDER_PAID";
  private static final String EVENT_TYPE_PHYSICAL_PAYMENT = "PHYSICAL_PAYMENT";

  private final ProcessedObservabilityEventRepository processedEventRepository;
  private final StoreRevenueDailyMetricRepository revenueMetricRepository;

  @KafkaListener(
      topics = "${application.kafka.topics.order-payments:shoploc.order-payments}",
      groupId = "${spring.kafka.consumer.group-id:observability-service-group}",
      containerFactory = "orderPaidListenerContainerFactory")
  @Transactional
  public void onOrderPaidBatch(List<OrderPaidEvent> events) {
    if (events == null || events.isEmpty()) {
      return;
    }
    List<RevenueEntry> entries = extractOrderPaidEntries(events);
    applyRevenueEntries(entries, EVENT_TYPE_ORDER_PAID);
  }

  @KafkaListener(
      topics = "${application.kafka.topics.physical-payments:shoploc.physical-payments}",
      groupId = "${spring.kafka.consumer.group-id:observability-service-group}",
      containerFactory = "physicalPaymentListenerContainerFactory")
  @Transactional
  public void onPhysicalPaymentBatch(List<PhysicalPaymentEvent> events) {
    if (events == null || events.isEmpty()) {
      return;
    }
    List<RevenueEntry> entries = extractPhysicalPaymentEntries(events);
    applyRevenueEntries(entries, EVENT_TYPE_PHYSICAL_PAYMENT);
  }

  private List<RevenueEntry> extractOrderPaidEntries(List<OrderPaidEvent> events) {
    List<RevenueEntry> entries = new ArrayList<>();
    for (OrderPaidEvent event : events) {
      if (!isValidOrderPaidEvent(event)) {
        continue;
      }
      String orderRef = event.orderReference().trim();
      LocalDate metricDate = toUtcDate(event.timestamp());
      for (OrderPaidEvent.StoreBreakdown store : event.stores()) {
        if (isValidStoreBreakdown(store)) {
          String key = EVENT_TYPE_ORDER_PAID + ":" + orderRef + ":" + store.storeUid();
          entries.add(
              new RevenueEntry(
                  key,
                  store.storeUid(),
                  metricDate,
                  StoreRevenueDailyMetric.CHANNEL_CLICK_AND_COLLECT,
                  store.amount().setScale(2, RoundingMode.HALF_UP)));
        }
      }
    }
    return entries;
  }

  private static boolean isValidOrderPaidEvent(OrderPaidEvent event) {
    return event != null
        && event.orderReference() != null
        && !event.orderReference().isBlank()
        && event.stores() != null
        && !event.stores().isEmpty();
  }

  private static boolean isValidStoreBreakdown(OrderPaidEvent.StoreBreakdown store) {
    return store != null
        && store.storeUid() != null
        && store.amount() != null
        && store.amount().compareTo(BigDecimal.ZERO) > 0;
  }

  private List<RevenueEntry> extractPhysicalPaymentEntries(List<PhysicalPaymentEvent> events) {
    List<RevenueEntry> entries = new ArrayList<>();
    for (PhysicalPaymentEvent event : events) {
      if (event == null
          || event.transactionReference() == null
          || event.transactionReference().isBlank()
          || event.storeUid() == null
          || event.amount() == null
          || event.amount().compareTo(BigDecimal.ZERO) <= 0) {
        continue;
      }
      String key = EVENT_TYPE_PHYSICAL_PAYMENT + ":" + event.transactionReference().trim();
      LocalDate metricDate = toUtcDate(event.timestamp());
      entries.add(
          new RevenueEntry(
              key,
              event.storeUid(),
              metricDate,
              StoreRevenueDailyMetric.CHANNEL_PHYSICAL,
              event.amount().setScale(2, RoundingMode.HALF_UP)));
    }
    return entries;
  }

  private void applyRevenueEntries(List<RevenueEntry> rawEntries, String eventType) {
    if (rawEntries.isEmpty()) {
      return;
    }
    Set<String> seenKeys = new HashSet<>();
    List<RevenueEntry> uniqueEntries = new ArrayList<>();
    for (RevenueEntry entry : rawEntries) {
      if (seenKeys.add(entry.eventKey())) {
        uniqueEntries.add(entry);
      }
    }

    Set<String> alreadyProcessed =
        processedEventRepository.findExistingKeys(
            uniqueEntries.stream().map(RevenueEntry::eventKey).toList());
    List<RevenueEntry> newEntries =
        uniqueEntries.stream()
            .filter(e -> !alreadyProcessed.contains(e.eventKey()))
            .toList();
    if (newEntries.isEmpty()) {
      return;
    }

    Instant now = Instant.now();
    List<ProcessedObservabilityEvent> logs =
        newEntries.stream()
            .map(e -> new ProcessedObservabilityEvent(e.eventKey(), eventType, now))
            .toList();
    processedEventRepository.saveAll(logs);

    Map<MetricKey, StoreRevenueDailyMetric> cache = new HashMap<>();
    for (RevenueEntry entry : newEntries) {
      MetricKey key = new MetricKey(entry.storeUid(), entry.metricDate(), entry.channel());
      StoreRevenueDailyMetric metric =
          cache.computeIfAbsent(key, k -> findOrCreateMetric(k, now));
      metric.setRevenueEur(metric.getRevenueEur().add(entry.amountEur()));
      metric.setTxCount(metric.getTxCount() + 1L);
      metric.setUpdatedAt(now);
    }
    revenueMetricRepository.saveAll(cache.values());

    if (log.isInfoEnabled()) {
      log.info(
          "Consumed {} {} revenue entries from Kafka into observability-db.",
          newEntries.size(),
          eventType);
    }
  }

  private StoreRevenueDailyMetric findOrCreateMetric(MetricKey key, Instant now) {
    return revenueMetricRepository
        .findByStoreUidAndMetricDateAndChannel(key.storeUid(), key.metricDate(), key.channel())
        .orElseGet(
            () ->
                StoreRevenueDailyMetric.builder()
                    .storeUid(key.storeUid())
                    .metricDate(key.metricDate())
                    .channel(key.channel())
                    .revenueEur(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                    .txCount(0L)
                    .updatedAt(now)
                    .build());
  }

  private static LocalDate toUtcDate(Instant timestamp) {
    Instant effective = timestamp != null ? timestamp : Instant.now();
    return LocalDate.ofInstant(effective, ZoneOffset.UTC);
  }

  private record RevenueEntry(
      String eventKey, UUID storeUid, LocalDate metricDate, String channel, BigDecimal amountEur) {}

  private record MetricKey(UUID storeUid, LocalDate metricDate, String channel) {}
}
