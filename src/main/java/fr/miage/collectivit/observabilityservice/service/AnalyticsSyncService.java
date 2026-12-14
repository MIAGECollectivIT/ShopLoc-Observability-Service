package fr.miage.collectivit.observabilityservice.service;

import fr.miage.collectivit.observabilityservice.client.LoyaltyServiceClient;
import fr.miage.collectivit.observabilityservice.client.LoyaltyServiceClient.LoyaltyDailyPointsDto;
import fr.miage.collectivit.observabilityservice.client.StoreServiceClient;
import fr.miage.collectivit.observabilityservice.client.StoreServiceClient.StoreCatalogItemDto;
import fr.miage.collectivit.observabilityservice.entity.StoreCatalogProjection;
import fr.miage.collectivit.observabilityservice.entity.StorePointsDailyMetric;
import fr.miage.collectivit.observabilityservice.repository.StoreCatalogProjectionRepository;
import fr.miage.collectivit.observabilityservice.repository.StorePointsDailyMetricRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;

/**
 * Synchronizes reference store metadata from Store Service and reconciles historical anonymized
 * loyalty aggregates from Loyalty Service (SLE-63 / SLE-312).
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.LawOfDemeter")
public class AnalyticsSyncService {

  private static final String DEFAULT_CATEGORY = "Autre";
  private static final String DEFAULT_SOURCE = "UNKNOWN";

  private final StoreServiceClient storeServiceClient;
  private final LoyaltyServiceClient loyaltyServiceClient;
  private final StoreCatalogProjectionRepository storeCatalogRepository;
  private final StorePointsDailyMetricRepository dailyMetricRepository;

  @Value("${observability.sync.enabled:true}")
  private boolean syncEnabled;

  @Value("${observability.sync.lookback-days:365}")
  private int lookbackDays;

  private volatile Instant lastSyncedAt;

  @EventListener(ApplicationReadyEvent.class)
  public void onApplicationReady() {
    if (!syncEnabled) {
      return;
    }
    try {
      syncStoreCatalog();
    } catch (RestClientException | DataAccessException ex) {
      if (log.isWarnEnabled()) {
        log.warn(
            "Initial store catalog sync deferred (upstream not ready yet): {}", ex.getMessage());
      }
    }
  }

  @Scheduled(
      initialDelayString = "${observability.sync.store-refresh-ms:300000}",
      fixedDelayString = "${observability.sync.store-refresh-ms:300000}")
  public void scheduledStoreCatalogRefresh() {
    if (!syncEnabled) {
      return;
    }
    syncStoreCatalog();
  }

  @Scheduled(cron = "${observability.sync.loyalty-reconcile-cron:0 0 3 * * *}")
  public void scheduledLoyaltyReconciliation() {
    if (!syncEnabled) {
      return;
    }
    reconcileLoyaltyMetrics();
  }

  public SyncResult syncAll() {
    int stores = syncStoreCatalog();
    int metricRows = reconcileLoyaltyMetrics();
    this.lastSyncedAt = Instant.now();
    return new SyncResult(stores, metricRows, this.lastSyncedAt);
  }

  @Transactional
  public synchronized int syncStoreCatalog() {
    List<StoreCatalogItemDto> remoteStores = storeServiceClient.fetchAllStoresIncludingRevoked();
    if (remoteStores.isEmpty()) {
      return 0;
    }

    Instant now = Instant.now();
    java.util.Map<UUID, StoreCatalogProjection> uniqueProjections = new java.util.LinkedHashMap<>();
    for (StoreCatalogItemDto dto : remoteStores) {
      if (dto != null && dto.uid() != null) {
        uniqueProjections.put(dto.uid(), toProjection(dto, now));
      }
    }

    storeCatalogRepository.saveAll(uniqueProjections.values());
    this.lastSyncedAt = now;
    if (log.isInfoEnabled()) {
      log.info(
          "Synchronized {} store projections into observability-db.", uniqueProjections.size());
    }
    return uniqueProjections.size();
  }

  @Transactional
  public Optional<StoreCatalogProjection> syncSingleStore(UUID storeUid) {
    return storeServiceClient
        .fetchStoreByUid(storeUid)
        .filter(dto -> dto.uid() != null)
        .map(dto -> storeCatalogRepository.save(toProjection(dto, Instant.now())));
  }

  @Transactional
  public int reconcileLoyaltyMetrics() {
    LocalDate to = LocalDate.now(ZoneOffset.UTC);
    LocalDate from = to.minusDays(Math.max(1, lookbackDays));
    List<LoyaltyDailyPointsDto> remoteRows = loyaltyServiceClient.fetchDailyPointsStats(from, to);

    if (remoteRows.isEmpty() && dailyMetricRepository.count() > 0L) {
      if (log.isDebugEnabled()) {
        log.debug("Loyalty stats fetch returned empty list; preserving existing cached metrics.");
      }
      return 0;
    }

    Instant now = Instant.now();
    dailyMetricRepository.deleteByMetricDateBetween(from, to);
    dailyMetricRepository.flush();

    List<StorePointsDailyMetric> entities = mapValidMetrics(remoteRows, now);
    dailyMetricRepository.saveAll(entities);
    this.lastSyncedAt = now;
    if (log.isInfoEnabled()) {
      log.info(
          "Reconciled {} anonymized daily loyalty metric rows ({} to {}).",
          entities.size(),
          from,
          to);
    }
    return entities.size();
  }

  public Instant getLastSyncedAt() {
    return lastSyncedAt;
  }

  private List<StorePointsDailyMetric> mapValidMetrics(
      List<LoyaltyDailyPointsDto> remoteRows, Instant now) {
    List<StorePointsDailyMetric> entities = new ArrayList<>(remoteRows.size());
    for (LoyaltyDailyPointsDto row : remoteRows) {
      if (row != null && row.storeUid() != null && row.metricDate() != null) {
        entities.add(toDailyMetricEntity(row, now));
      }
    }
    return entities;
  }

  private StorePointsDailyMetric toDailyMetricEntity(LoyaltyDailyPointsDto row, Instant now) {
    String source =
        row.sourceType() != null && !row.sourceType().isBlank()
            ? row.sourceType().trim()
            : DEFAULT_SOURCE;
    BigDecimal earned =
        row.pointsEarned() != null
            ? row.pointsEarned().setScale(1, RoundingMode.HALF_UP)
            : BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
    BigDecimal redeemed =
        row.pointsRedeemed() != null
            ? row.pointsRedeemed().setScale(1, RoundingMode.HALF_UP)
            : BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
    return StorePointsDailyMetric.builder()
        .storeUid(row.storeUid())
        .metricDate(row.metricDate())
        .sourceType(source)
        .pointsEarned(earned)
        .pointsRedeemed(redeemed)
        .earnTxCount(Math.max(0L, row.earnTransactionCount()))
        .redeemTxCount(Math.max(0L, row.redeemTransactionCount()))
        .updatedAt(now)
        .build();
  }

  private StoreCatalogProjection toProjection(StoreCatalogItemDto dto, Instant syncedAt) {
    String storeName =
        dto.name() != null && !dto.name().isBlank() ? dto.name().trim() : null;
    String category =
        dto.category() != null && !dto.category().isBlank()
            ? dto.category().trim()
            : DEFAULT_CATEGORY;
    String status =
        dto.status() != null && !dto.status().isBlank()
            ? dto.status().trim().toUpperCase(Locale.ROOT)
            : StoreCatalogProjection.STATUS_ACTIVE;
    return StoreCatalogProjection.builder()
        .storeUid(dto.uid())
        .storeName(storeName)
        .category(category)
        .status(status)
        .ownerUid(dto.ownerUid())
        .syncedAt(syncedAt)
        .build();
  }

  public record SyncResult(int storesSynced, int loyaltyMetricRowsSynced, Instant syncedAt) {}
}
