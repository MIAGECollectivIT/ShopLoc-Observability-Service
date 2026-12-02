package fr.miage.collectivit.observabilityservice.service;

import fr.miage.collectivit.observabilityservice.entity.StoreCatalogProjection;
import java.text.Collator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Extracts eligible anonymized comparison categories containing at least {@code minStores} active
 * establishments, sorted using French collation rules (SLE-63).
 */
@SuppressWarnings("PMD.LawOfDemeter")
final class BenchmarkCategoryResolver {

  private BenchmarkCategoryResolver() {}

  static List<String> extractEligibleCategories(
      List<StoreCatalogProjection> activeStores, int minStores) {
    Map<String, CategoryCount> counts = new LinkedHashMap<>();
    for (StoreCatalogProjection store : activeStores) {
      String raw = store.getCategory();
      if (raw == null || raw.isBlank()) {
        continue;
      }
      String trimmed = raw.trim();
      String key = trimmed.toLowerCase(Locale.ROOT);
      CategoryCount entry = counts.computeIfAbsent(key, ignored -> createCategoryCount(trimmed));
      entry.increment();
    }

    Collator frenchCollator = Collator.getInstance(Locale.FRENCH);
    return counts.values().stream()
        .filter(entry -> entry.count >= minStores)
        .map(entry -> entry.label)
        .sorted(frenchCollator)
        .toList();
  }

  private static CategoryCount createCategoryCount(String label) {
    return new CategoryCount(label);
  }

  private static final class CategoryCount {
    private final String label;
    private int count;

    private CategoryCount(String label) {
      this.label = label;
    }

    private void increment() {
      this.count++;
    }
  }
}
