package fr.miage.collectivit.observabilityservice.service;

import fr.miage.collectivit.observabilityservice.entity.StoreCatalogProjection;
import fr.miage.collectivit.observabilityservice.repository.StoreCatalogProjectionRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Shared store-catalog filtering and percentage calculation helpers for admin analytics. */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.LawOfDemeter")
public class AdminAnalyticsHelper {

  public static final String FILTER_ALL = "ALL";
  private static final String DEFAULT_CATEGORY = "Autre";
  private static final BigDecimal HUNDRED = new BigDecimal("100");

  private final StoreCatalogProjectionRepository storeCatalogRepository;

  public Map<UUID, StoreCatalogProjection> loadStoreMap() {
    Map<UUID, StoreCatalogProjection> map = new HashMap<>();
    for (StoreCatalogProjection p : storeCatalogRepository.findAll()) {
      map.put(p.getStoreUid(), p);
    }
    return map;
  }

  public List<String> extractCategories(Map<UUID, StoreCatalogProjection> storeMap) {
    return storeMap.values().stream()
        .map(StoreCatalogProjection::getCategory)
        .filter(c -> c != null && !c.isBlank())
        .distinct()
        .sorted()
        .toList();
  }

  public Set<UUID> filterStoreUids(
      Map<UUID, StoreCatalogProjection> storeMap, String normalizedCategory) {
    if (FILTER_ALL.equals(normalizedCategory)) {
      return storeMap.keySet();
    }
    Set<UUID> matching = new HashSet<>();
    for (StoreCatalogProjection p : storeMap.values()) {
      if (normalizedCategory.equalsIgnoreCase(p.getCategory())) {
        matching.add(p.getStoreUid());
      }
    }
    return matching;
  }

  public boolean matchesStoreFilter(
      UUID storeUid, Set<UUID> matchingStoreUids, String normalizedCategory) {
    return FILTER_ALL.equals(normalizedCategory) || matchingStoreUids.contains(storeUid);
  }

  public String resolveStoreCategory(Map<UUID, StoreCatalogProjection> storeMap, UUID storeUid) {
    StoreCatalogProjection p = storeMap.get(storeUid);
    if (p != null && p.getCategory() != null && !p.getCategory().isBlank()) {
      return p.getCategory();
    }
    return DEFAULT_CATEGORY;
  }

  public String resolveStoreName(Map<UUID, StoreCatalogProjection> storeMap, UUID storeUid) {
    StoreCatalogProjection p = storeMap.get(storeUid);
    if (p != null && p.getStoreName() != null && !p.getStoreName().isBlank()) {
      return p.getStoreName();
    }
    return "Commerce " + storeUid.toString().substring(0, 8);
  }

  public String normalizeCategoryFilter(String category) {
    if (category == null || category.isBlank() || FILTER_ALL.equalsIgnoreCase(category.trim())) {
      return FILTER_ALL;
    }
    return category.trim();
  }

  public BigDecimal computePercent(BigDecimal part, BigDecimal total) {
    if (total == null || total.compareTo(BigDecimal.ZERO) <= 0) {
      return BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
    }
    return part.multiply(HUNDRED).divide(total, 1, RoundingMode.HALF_UP);
  }
}

