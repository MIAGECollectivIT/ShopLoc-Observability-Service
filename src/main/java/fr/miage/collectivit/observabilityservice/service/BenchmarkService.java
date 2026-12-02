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
import fr.miage.collectivit.observabilityservice.service.BenchmarkTimeSeriesBuilder.BenchmarkContext;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Computes strictly anonymized sector loyalty benchmarks for a given store (SLE-63 / SLE-314).
 *
 * <p>Supports comparing a store against its own category (default), another eligible store
 * category, or all active stores across the network ({@code ALL}).
 *
 * <p>Guarantees:
 *
 * <ul>
 *   <li>Access restricted to the store's MERCHANT owner or an ADMIN.
 *   <li>REVOKED stores are excluded from sector counts and averages.
 *   <li>If fewer than {@code minStoresPerCategory} active stores exist in the selected comparison
 *       pool (default 2), the benchmark is automatically disabled with zero peer metrics returned.
 *   <li>Only categories with at least {@code minStoresPerCategory} active stores are exposed in
 *       {@code availableCategories}.
 *   <li>No peer names, peer UIDs, or customer personal data are ever returned.
 * </ul>
 */
@Service
@SuppressWarnings("PMD.LawOfDemeter")
public class BenchmarkService {

  public static final String REASON_INSUFFICIENT_SECTOR_PEERS = "INSUFFICIENT_SECTOR_PEERS";
  public static final String SCOPE_OWN_CATEGORY = "OWN_CATEGORY";
  public static final String SCOPE_OTHER_CATEGORY = "OTHER_CATEGORY";
  public static final String SCOPE_ALL = "ALL";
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
    return getStoreBenchmark(storeUid, period, null, callerUserId, callerRole);
  }

  @Transactional(readOnly = true)
  public StoreBenchmarkResponse getStoreBenchmark(
      UUID storeUid,
      BenchmarkPeriod period,
      String comparisonCategoryParam,
      String callerUserId,
      String callerRole) {
    StoreCatalogProjection targetStore = resolveTargetStore(storeUid);
    verifyCallerAccess(targetStore, callerUserId, callerRole);

    LocalDate to = LocalDate.now(clock.withZone(ZoneOffset.UTC));
    LocalDate from = to.minusDays(period.getDays() - 1L);

    List<StoreCatalogProjection> allActiveStores =
        storeCatalogRepository.findByStatusIgnoreCase(StoreCatalogProjection.STATUS_ACTIVE);
    List<String> availableCategories =
        BenchmarkCategoryResolver.extractEligibleCategories(allActiveStores, minStoresPerCategory);
    ComparisonSelection selection =
        resolveComparisonSelection(targetStore, comparisonCategoryParam, allActiveStores);

    int sectorStoreCount = selection.stores().size();
    Instant lastSync = resolveLastSyncTimestamp(targetStore);

    if (sectorStoreCount < minStoresPerCategory) {
      return buildUnavailableResponse(
          targetStore,
          selection,
          availableCategories,
          period,
          from,
          to,
          sectorStoreCount,
          lastSync);
    }

    Set<UUID> comparisonStoreUids = new LinkedHashSet<>();
    for (StoreCatalogProjection store : selection.stores()) {
      comparisonStoreUids.add(store.getStoreUid());
    }

    Set<UUID> queryStoreUids = new LinkedHashSet<>(comparisonStoreUids);
    queryStoreUids.add(storeUid);

    List<StorePointsDailyMetric> metrics =
        dailyMetricRepository.findByStoreUidInAndMetricDateBetween(queryStoreUids, from, to);
    StoreLoyaltyRateDto storeLoyaltyRate = resolveStoreLoyaltyRate(storeUid);

    BenchmarkContext context =
        new BenchmarkContext(
            targetStore,
            selection.scope(),
            selection.category(),
            availableCategories,
            period,
            from,
            to,
            comparisonStoreUids,
            storeLoyaltyRate,
            lastSync);

    return BenchmarkTimeSeriesBuilder.buildAvailableResponse(context, metrics);
  }

  private ComparisonSelection resolveComparisonSelection(
      StoreCatalogProjection targetStore,
      String comparisonCategoryParam,
      List<StoreCatalogProjection> allActiveStores) {
    String trimmed = comparisonCategoryParam == null ? "" : comparisonCategoryParam.trim();

    if (SCOPE_ALL.equalsIgnoreCase(trimmed)) {
      return new ComparisonSelection(SCOPE_ALL, null, allActiveStores);
    }

    if (trimmed.isEmpty() || trimmed.equalsIgnoreCase(targetStore.getCategory())) {
      List<StoreCatalogProjection> ownStores =
          filterByCategory(allActiveStores, targetStore.getCategory());
      return new ComparisonSelection(SCOPE_OWN_CATEGORY, targetStore.getCategory(), ownStores);
    }

    List<StoreCatalogProjection> otherStores = filterByCategory(allActiveStores, trimmed);
    String resolvedLabel = otherStores.isEmpty() ? trimmed : otherStores.getFirst().getCategory();
    return new ComparisonSelection(SCOPE_OTHER_CATEGORY, resolvedLabel, otherStores);
  }

  private List<StoreCatalogProjection> filterByCategory(
      List<StoreCatalogProjection> activeStores, String category) {
    return activeStores.stream()
        .filter(
            store -> store.getCategory() != null && store.getCategory().equalsIgnoreCase(category))
        .toList();
  }

  private StoreLoyaltyRateDto resolveStoreLoyaltyRate(UUID storeUid) {
    if (loyaltyServiceClient == null) {
      return StoreLoyaltyRateDto.defaultRate();
    }
    StoreLoyaltyRateDto fetched = loyaltyServiceClient.fetchStoreLoyaltyRate(storeUid);
    return StoreLoyaltyRateDto.safeOrDefault(fetched);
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
      ComparisonSelection selection,
      List<String> availableCategories,
      BenchmarkPeriod period,
      LocalDate from,
      LocalDate to,
      int sectorStoreCount,
      Instant lastSync) {
    return new StoreBenchmarkResponse(
        targetStore.getStoreUid(),
        targetStore.getCategory(),
        selection.scope(),
        selection.category(),
        availableCategories,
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

  private record ComparisonSelection(
      String scope, String category, List<StoreCatalogProjection> stores) {}
}
