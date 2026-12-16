package fr.miage.collectivit.observabilityservice.service;

import fr.miage.collectivit.observabilityservice.client.SalesServiceClient;
import fr.miage.collectivit.observabilityservice.client.SalesServiceClient.UserSalesActivityDto;
import fr.miage.collectivit.observabilityservice.client.UsersServiceClient;
import fr.miage.collectivit.observabilityservice.client.UsersServiceClient.AnonymizedUserProfileDto;
import fr.miage.collectivit.observabilityservice.entity.StoreCatalogProjection;
import fr.miage.collectivit.observabilityservice.entity.StoreGiftRedemptionDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StorePointsDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StoreRevenueDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StoreVfpSegmentDailyMetric;
import fr.miage.collectivit.observabilityservice.repository.StoreGiftRedemptionDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StorePointsDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreRevenueDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreVfpSegmentDailyMetricRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Generates UTF-8 CSV exports for sales synthesis and anonymized user metrics over a selected
 * period (SLE-66).
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({
  "PMD.LawOfDemeter",
  "PMD.CouplingBetweenObjects",
  "PMD.TooManyMethods",
  "PMD.GodClass"
})
public class AdminCsvExportService {

  private static final String UTF8_BOM = "\uFEFF";
  private static final String LINE_BREAK = "\r\n";
  private static final String TYPE_USERS = "USERS";
  private static final String TYPE_SHOPS = "SHOPS";
  private static final String TYPE_TRANSACTIONS = "TRANSACTIONS";
  private static final String COMMA_SEPARATOR = ",";

  private final AdminAnalyticsHelper helper;
  private final AdminShopsCsvBuilder shopsCsvBuilder;
  private final AdminTransactionsCsvBuilder transactionsCsvBuilder;
  private final StoreVfpSegmentDailyMetricRepository vfpSegmentRepository;
  private final StoreRevenueDailyMetricRepository revenueRepository;
  private final StoreGiftRedemptionDailyMetricRepository giftRepository;
  private final StorePointsDailyMetricRepository pointsRepository;
  private final UsersServiceClient usersServiceClient;
  private final SalesServiceClient salesServiceClient;

  @Transactional(readOnly = true)
  public byte[] exportCsv(String exportType, LocalDate from, LocalDate to, String separatorParam) {
    return exportCsv(exportType, from, to, separatorParam, null);
  }

  @Transactional(readOnly = true)
  public byte[] exportCsv(
      String exportType,
      LocalDate from,
      LocalDate to,
      String separatorParam,
      String authorizationHeader) {
    char separator = resolveSeparator(separatorParam);
    String csvContent;
    if (TYPE_USERS.equalsIgnoreCase(exportType)) {
      csvContent = buildUsersCsv(from, to, separator, authorizationHeader);
    } else if (TYPE_SHOPS.equalsIgnoreCase(exportType)) {
      csvContent = shopsCsvBuilder.buildShopsCsv(from, to, separator);
    } else if (TYPE_TRANSACTIONS.equalsIgnoreCase(exportType)) {
      csvContent =
          transactionsCsvBuilder.buildTransactionsCsv(from, to, separator, authorizationHeader);
    } else {
      csvContent = buildSalesCsv(from, to, separator);
    }
    return (UTF8_BOM + csvContent).getBytes(StandardCharsets.UTF_8);
  }

  public static char resolveSeparator(String separatorParam) {
    if (COMMA_SEPARATOR.equals(separatorParam)) {
      return ',';
    }
    return ';';
  }

  private String buildSalesCsv(LocalDate from, LocalDate to, char sep) {
    Map<UUID, StoreCatalogProjection> storeMap = helper.loadStoreMap();
    Map<String, String> giftsByStoreDate = loadGiftNamesByStoreDate(from, to);
    Map<String, BigDecimal> pointsByStoreDateChannel = loadEarnedPoints(from, to);

    List<SalesCsvRow> rows =
        collectSalesRows(from, to, storeMap, giftsByStoreDate, pointsByStoreDateChannel);

    StringBuilder sb = new StringBuilder();
    appendCsvRow(
        sb,
        sep,
        "date",
        "montant_eur",
        "categorie_magasin",
        "statut_vfp",
        "categorie_partenaire",
        "cadeau",
        "type_vente",
        "points_gagnes");

    for (SalesCsvRow row : rows) {
      appendCsvRow(
          sb,
          sep,
          row.date.toString(),
          row.amountEur.setScale(2, RoundingMode.HALF_UP).toPlainString(),
          row.storeCategory,
          row.vfpStatus,
          row.partnerCategory,
          row.giftName,
          row.saleType,
          row.pointsEarned.setScale(1, RoundingMode.HALF_UP).toPlainString());
    }
    return sb.toString();
  }

  private List<SalesCsvRow> collectSalesRows(
      LocalDate from,
      LocalDate to,
      Map<UUID, StoreCatalogProjection> storeMap,
      Map<String, String> giftsByStoreDate,
      Map<String, BigDecimal> pointsByStoreDateChannel) {
    List<StoreVfpSegmentDailyMetric> vfpRows =
        vfpSegmentRepository.findByMetricDateBetween(from, to);
    List<SalesCsvRow> result = new ArrayList<>();

    if (!vfpRows.isEmpty()) {
      for (StoreVfpSegmentDailyMetric row : vfpRows) {
        String category = helper.resolveStoreCategory(storeMap, row.getStoreUid());
        String gift =
            giftsByStoreDate.getOrDefault(storeDateKey(row.getStoreUid(), row.getMetricDate()), "");
        BigDecimal points =
            pointsByStoreDateChannel.getOrDefault(
                storeDateChannelKey(row.getStoreUid(), row.getMetricDate(), row.getChannel()),
                BigDecimal.ZERO);
        result.add(
            new SalesCsvRow(
                row.getMetricDate(),
                row.getRevenueEur(),
                category,
                row.getVfpStatus(),
                category,
                gift,
                formatSaleType(row.getChannel()),
                points));
      }
    } else {
      for (StoreRevenueDailyMetric row : revenueRepository.findByMetricDateBetween(from, to)) {
        String category = helper.resolveStoreCategory(storeMap, row.getStoreUid());
        String gift =
            giftsByStoreDate.getOrDefault(storeDateKey(row.getStoreUid(), row.getMetricDate()), "");
        BigDecimal points =
            pointsByStoreDateChannel.getOrDefault(
                storeDateChannelKey(row.getStoreUid(), row.getMetricDate(), row.getChannel()),
                BigDecimal.ZERO);
        result.add(
            new SalesCsvRow(
                row.getMetricDate(),
                row.getRevenueEur(),
                category,
                StoreVfpSegmentDailyMetric.STATUS_STANDARD,
                category,
                gift,
                formatSaleType(row.getChannel()),
                points));
      }
    }

    result.sort(Comparator.comparing(SalesCsvRow::date).reversed());
    return result;
  }

  private String buildUsersCsv(LocalDate from, LocalDate to, char sep, String authorizationHeader) {
    List<AnonymizedUserProfileDto> profiles =
        authorizationHeader != null && !authorizationHeader.isBlank()
            ? usersServiceClient.fetchAnonymizedProfiles(authorizationHeader)
            : usersServiceClient.fetchAnonymizedProfiles();
    List<UserSalesActivityDto> activities =
        authorizationHeader != null && !authorizationHeader.isBlank()
            ? salesServiceClient.fetchUserActivity(from, to, authorizationHeader)
            : salesServiceClient.fetchUserActivity(from, to);

    Map<String, AnonymizedUserProfileDto> profileByHash = new HashMap<>();
    for (AnonymizedUserProfileDto p : profiles) {
      if (p.userHash() != null) {
        profileByHash.put(p.userHash(), p);
      }
    }

    StringBuilder sb = new StringBuilder();
    appendCsvRow(
        sb,
        sep,
        "tranche_age",
        "solde_wallet_eur",
        "statut",
        "categorie_utilisateur",
        "date_dernier_achat");

    List<UserSalesActivityDto> sorted =
        activities.stream()
            .sorted(
                Comparator.comparing(
                    UserSalesActivityDto::lastPurchaseDate,
                    Comparator.nullsLast(Comparator.reverseOrder())))
            .toList();

    for (UserSalesActivityDto act : sorted) {
      appendUserActivityRow(sb, sep, act, profileByHash.get(act.userHash()));
    }
    return sb.toString();
  }

  private void appendUserActivityRow(
      StringBuilder sb, char sep, UserSalesActivityDto act, AnonymizedUserProfileDto profile) {
    String ageBracket =
        profile != null && profile.ageBracket() != null ? profile.ageBracket() : "Non renseigné";
    String status = profile != null && profile.status() != null ? profile.status() : "ACTIVE";
    String userCategory =
        profile != null && profile.userCategory() != null ? profile.userCategory() : "CLIENT";
    BigDecimal balance =
        act.walletBalanceEur() != null
            ? act.walletBalanceEur().setScale(2, RoundingMode.HALF_UP)
            : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    String lastDate = act.lastPurchaseDate() != null ? act.lastPurchaseDate().toString() : "";

    appendCsvRow(sb, sep, ageBracket, balance.toPlainString(), status, userCategory, lastDate);
  }

  private Map<String, String> loadGiftNamesByStoreDate(LocalDate from, LocalDate to) {
    Map<String, List<String>> grouped = new LinkedHashMap<>();
    for (StoreGiftRedemptionDailyMetric row : giftRepository.findByMetricDateBetween(from, to)) {
      String key = storeDateKey(row.getStoreUid(), row.getMetricDate());
      grouped.computeIfAbsent(key, ignored -> createList()).add(row.getGiftName());
    }
    Map<String, String> joined = new HashMap<>();
    for (Map.Entry<String, List<String>> e : grouped.entrySet()) {
      joined.put(e.getKey(), e.getValue().stream().distinct().collect(Collectors.joining(" / ")));
    }
    return joined;
  }

  private Map<String, BigDecimal> loadEarnedPoints(LocalDate from, LocalDate to) {
    Map<String, BigDecimal> map = new HashMap<>();
    for (StorePointsDailyMetric row : pointsRepository.findByMetricDateBetween(from, to)) {
      String key = storeDateChannelKey(row.getStoreUid(), row.getMetricDate(), row.getSourceType());
      map.merge(key, row.getPointsEarned(), BigDecimal::add);
    }
    return map;
  }

  private static List<String> createList() {
    return new ArrayList<>();
  }

  private static String storeDateKey(UUID storeUid, LocalDate date) {
    return storeUid + "::" + date;
  }

  private static String storeDateChannelKey(UUID storeUid, LocalDate date, String channel) {
    String norm = channel != null ? channel.trim().toUpperCase(Locale.ROOT) : "";
    return storeUid + "::" + date + "::" + norm;
  }

  private static String formatSaleType(String channel) {
    if (StoreRevenueDailyMetric.CHANNEL_CLICK_AND_COLLECT.equalsIgnoreCase(channel)) {
      return "Click & Collect";
    }
    return "Physique";
  }

  static void appendCsvRow(StringBuilder sb, char sep, String... values) {
    for (int i = 0; i < values.length; i++) {
      if (i > 0) {
        sb.append(sep);
      }
      sb.append(escapeCsv(values[i], sep));
    }
    sb.append(LINE_BREAK);
  }

  private static String escapeCsv(String raw, char sep) {
    String val = raw != null ? raw : "";
    boolean needsQuotes =
        val.indexOf(sep) >= 0
            || val.indexOf('"') >= 0
            || val.indexOf('\n') >= 0
            || val.indexOf('\r') >= 0;
    if (!needsQuotes) {
      return val;
    }
    return '"' + val.replace("\"", "\"\"") + '"';
  }

  private record SalesCsvRow(
      LocalDate date,
      BigDecimal amountEur,
      String storeCategory,
      String vfpStatus,
      String partnerCategory,
      String giftName,
      String saleType,
      BigDecimal pointsEarned) {}
}
