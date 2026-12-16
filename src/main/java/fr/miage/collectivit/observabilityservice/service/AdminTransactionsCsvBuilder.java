package fr.miage.collectivit.observabilityservice.service;

import fr.miage.collectivit.observabilityservice.client.SalesServiceClient;
import fr.miage.collectivit.observabilityservice.client.SalesServiceClient.RawTransactionDto;
import fr.miage.collectivit.observabilityservice.entity.StoreCatalogProjection;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Builds the raw per-store transactions CSV export (SLE-66). A multi-store Click &amp; Collect
 * order produces one row per store sharing the same {@code transaction_reference}.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.LawOfDemeter")
public class AdminTransactionsCsvBuilder {

  private final AdminAnalyticsHelper helper;
  private final SalesServiceClient salesServiceClient;

  public String buildTransactionsCsv(
      LocalDate from, LocalDate to, char sep, String authorizationHeader) {
    Map<UUID, StoreCatalogProjection> storeMap = helper.loadStoreMap();
    List<RawTransactionDto> rows =
        salesServiceClient.fetchRawTransactions(from, to, authorizationHeader);

    StringBuilder sb = new StringBuilder();
    AdminCsvExportService.appendCsvRow(
        sb,
        sep,
        "transaction_reference",
        "timestamp_utc",
        "channel",
        "store_uid",
        "store_name",
        "amount_eur",
        "currency",
        "items_count",
        "points_cost",
        "points_earned",
        "payment_method",
        "status",
        "user_hash");

    for (RawTransactionDto row : rows) {
      String storeName = resolveStoreName(storeMap, row.storeUid(), row.storeName());
      AdminCsvExportService.appendCsvRow(
          sb,
          sep,
          safe(row.transactionReference()),
          row.timestampUtc() != null ? row.timestampUtc().toString() : "",
          safe(row.channel()),
          row.storeUid() != null ? row.storeUid().toString() : "",
          storeName,
          formatAmount(row.amountEur(), 2),
          safe(row.currency()),
          String.valueOf(row.itemsCount()),
          String.valueOf(row.pointsCost()),
          formatAmount(row.pointsEarned(), 1),
          safe(row.paymentMethod()),
          safe(row.status()),
          safe(row.userHash()));
    }
    return sb.toString();
  }

  private static String resolveStoreName(
      Map<UUID, StoreCatalogProjection> storeMap, UUID storeUid, String fallbackName) {
    if (storeUid != null) {
      StoreCatalogProjection store = storeMap.get(storeUid);
      if (store != null && store.getStoreName() != null && !store.getStoreName().isBlank()) {
        return store.getStoreName();
      }
    }
    return fallbackName != null ? fallbackName : "";
  }

  private static String formatAmount(BigDecimal value, int scale) {
    return (value != null ? value : BigDecimal.ZERO)
        .setScale(scale, RoundingMode.HALF_UP)
        .toPlainString();
  }

  private static String safe(String value) {
    return value != null ? value : "";
  }
}

