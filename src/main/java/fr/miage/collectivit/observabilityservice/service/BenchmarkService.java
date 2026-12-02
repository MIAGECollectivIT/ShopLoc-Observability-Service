package fr.miage.collectivit.observabilityservice.service;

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
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Computes strictly anonymized sector loyalty benchmarks for a given store (SLE-63 / SLE-314).
 *
 * <p>Guarantees:
 *
 * <ul>
 *   <li>Access restricted to the store's MERCHANT owner or an ADMIN.
 *   <li>REVOKED stores are excluded from sector counts and averages.
 *   <li>If fewer than {@code minStoresPerCategory} active stores exist in the category (default 2),
 *       the benchmark is automatically disabled with zero sector metrics returned.
 *   <li>No peer names, peer UIDs, or customer personal data are ever returned.
 * </ul>
 */
@Service
@SuppressWarnings("PMD.LawOfDemeter")
public class BenchmarkService {

  public static final String REASON_INSUFFICIENT_SECTOR_PEERS = "INSUFFICIENT_SECTOR_PEERS";
  private static final String ROLE_ADMIN = "ADMIN";

  private final StoreCatalogProjectionRepository storeCatalogRepository;
  private final StorePointsDailyMetricRepository dailyMetricRepository;
  private final AnalyticsSyncService analyticsSyncService;
  private final LoyaltyServiceClient loyaltyServiceClient;
  private final Clock clock;
  private final int minStoresPerCategory;

  @Autowired
  public BenchmarkService(
      StoreCatalogProjectionRepository storeCatalogRepository,
      StorePointsDailyMetricRepository dailyMetricRepository,
      AnalyticsSyncService analyticsSyncService,
      LoyaltyServiceClient loyaltyServiceClient,
      @Value("${observability.benchmark.min-stores-per-category:2}") int minStoresPerCategory) {
    this(
        storeCatalogRepository,
        dailyMetricRepository,
        analyticsSyncService,
        loyaltyServiceClient,
        Clock.systemUTC(),
        minStoresPerCategory);
  }

  BenchmarkService(
      StoreCatalogProjectionRepository storeCatalogRepository,
      StorePointsDailyMetricRepository dailyMetricRepository,
      AnalyticsSyncService analyticsSyncService,
      LoyaltyServiceClient loyaltyServiceClient,
      Clock clock,
      int minStoresPerCategory) {
    this.storeCatalogRepository = storeCatalogRepository;
    this.dailyMetricRepository = dailyMetricRepository;
    this.analyticsSyncService = analyticsSyncService;
    this.loyaltyServiceClient = loyaltyServiceClient;
    this.clock = clock;
    this.minStoresPerCategory = Math.max(2, minStoresPerCategory);
  }

  @Transactional(readOnly = true)
  public StoreBenchmarkResponse getStoreBenchmark(
      UUID storeUid, BenchmarkPeriod period, String callerUserId, String callerRole) {
    StoreCatalogProjection targetStore = resolveTargetStore(storeUid);
    verifyCallerAccess(targetStore, callerUserId, callerRole);

    LocalDate to = LocalDate.now(clock.withZone(ZoneOffset.UTC));
    LocalDate from = to.minusDays(period.getDays() - 1L);

    List<StoreCatalogProjection> activeSectorStores =
        storeCatalogRepository.findByCategoryIgnoreCaseAndStatusIgnoreCase(
            targetStore.getCategory(), StoreCatalogProjection.STATUS_ACTIVE);

    int sectorStoreCount = activeSectorStores.size();
    Instant lastSync = resolveLastSyncTimestamp(targetStore);

    if (sectorStoreCount < minStoresPerCategory) {
      return buildUnavailableResponse(targetStore, period, from, to, sectorStoreCount, lastSync);
    }

    List<UUID> sectorStoreUids =
        activeSectorStores.stream().map(StoreCatalogProjection::getStoreUid).toList();
    List<StorePointsDailyMetric> sectorMetrics =
        dailyMetricRepository.findByStoreUidInAndMetricDateBetween(sectorStoreUids, from, to);
    StoreLoyaltyRateDto storeLoyaltyRate = resolveStoreLoyaltyRate(storeUid);

    return BenchmarkTimeSeriesBuilder.buildAvailableResponse(
        targetStore, period, from, to, sectorStoreCount, sectorMetrics, storeLoyaltyRate, lastSync);
  }

  private StoreLoyaltyRateDto resolveStoreLoyaltyRate(UUID storeUid) {
    if (loyaltyServiceClient == null) {
      return StoreLoyaltyRateDto.defaultRate();
    }
    StoreLoyaltyRateDto fetched = loyaltyServiceClient.fetchStoreLoyaltyRate(storeUid);
    return fetched != null && fetched.isValid() ? fetched : StoreLoyaltyRateDto.defaultRate();
  }

  private StoreCatalogProjection resolveTargetStore(UUID storeUid) {
    return storeCatalogRepository
        .findById(storeUid)
        .or(
            () ->
                analyticsSyncService != null
                    ? analyticsSyncService.syncSingleStore(storeUid)
                    : Optional.empty())
        .orElseThrow(() -> new StoreNotFoundException(storeUid));
  }

  private void verifyCallerAccess(
      StoreCatalogProjection targetStore, String callerUserId, String callerRole) {
    if (ROLE_ADMIN.equalsIgnoreCase(callerRole)) {
      return;
    }
    if (callerUserId == null || callerUserId.isBlank() || targetStore.getOwnerUid() == null) {
      throw new StoreAccessDeniedException(
          "Vous n'êtes pas autorisé à consulter le benchmark de ce commerce.");
    }
    if (!targetStore.getOwnerUid().toString().equalsIgnoreCase(callerUserId.trim())) {
      throw new StoreAccessDeniedException(
          "Accès refusé : seul le propriétaire du commerce ou un administrateur peut consulter ce benchmark.");
    }
  }

  private StoreBenchmarkResponse buildUnavailableResponse(
      StoreCatalogProjection targetStore,
      BenchmarkPeriod period,
      LocalDate from,
      LocalDate to,
      int sectorStoreCount,
      Instant lastSync) {
    return new StoreBenchmarkResponse(
        targetStore.getStoreUid(),
        targetStore.getCategory(),
        period.getCode(),
        period.getGranularity(),
        from,
        to,
        false,
        REASON_INSUFFICIENT_SECTOR_PEERS,
        sectorStoreCount,
        null,
        null,
        null,
        null,
        List.of(),
        List.of(),
        lastSync);
  }

  private Instant resolveLastSyncTimestamp(StoreCatalogProjection targetStore) {
    if (analyticsSyncService != null && analyticsSyncService.getLastSyncedAt() != null) {
      return analyticsSyncService.getLastSyncedAt();
    }
    return targetStore.getSyncedAt();
  }
}
