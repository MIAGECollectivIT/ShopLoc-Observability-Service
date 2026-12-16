package fr.miage.collectivit.observabilityservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import fr.miage.collectivit.observabilityservice.client.SalesServiceClient;
import fr.miage.collectivit.observabilityservice.client.SalesServiceClient.RawTransactionDto;
import fr.miage.collectivit.observabilityservice.client.SalesServiceClient.UserSalesActivityDto;
import fr.miage.collectivit.observabilityservice.client.UsersServiceClient;
import fr.miage.collectivit.observabilityservice.client.UsersServiceClient.AnonymizedUserProfileDto;
import fr.miage.collectivit.observabilityservice.entity.StoreCatalogProjection;
import fr.miage.collectivit.observabilityservice.entity.StoreGiftRedemptionDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StorePointsDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StoreProductDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StoreRevenueDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StoreVfpSegmentDailyMetric;
import fr.miage.collectivit.observabilityservice.repository.StoreCatalogProjectionRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreGiftRedemptionDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StorePointsDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreProductDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreRevenueDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreVfpSegmentDailyMetricRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("AdminCsvExportService Tests (SLE-66)")
class AdminCsvExportServiceTest {

  private static final UUID STORE_1 = UUID.fromString("11111111-1111-1111-1111-111111111111");
  private static final UUID GIFT_1 = UUID.fromString("a1111111-1111-1111-1111-111111111101");

  @Mock private StoreCatalogProjectionRepository storeCatalogRepository;
  @Mock private StoreVfpSegmentDailyMetricRepository vfpSegmentRepository;
  @Mock private StoreRevenueDailyMetricRepository revenueRepository;
  @Mock private StoreProductDailyMetricRepository productRepository;
  @Mock private StoreGiftRedemptionDailyMetricRepository giftRepository;
  @Mock private StorePointsDailyMetricRepository pointsRepository;
  @Mock private UsersServiceClient usersServiceClient;
  @Mock private SalesServiceClient salesServiceClient;

  private AdminCsvExportService service;

  @BeforeEach
  void setUp() {
    AdminAnalyticsHelper helper = new AdminAnalyticsHelper(storeCatalogRepository);
    AdminShopsCsvBuilder shopsCsvBuilder =
        new AdminShopsCsvBuilder(
            helper, revenueRepository, productRepository, giftRepository, pointsRepository);
    AdminTransactionsCsvBuilder transactionsCsvBuilder =
        new AdminTransactionsCsvBuilder(helper, salesServiceClient);
    service =
        new AdminCsvExportService(
            helper,
            shopsCsvBuilder,
            transactionsCsvBuilder,
            vfpSegmentRepository,
            revenueRepository,
            giftRepository,
            pointsRepository,
            usersServiceClient,
            salesServiceClient);
  }

  @Test
  @DisplayName("Should export UTF-8 sales CSV with points earned, gifts, and semicolon separator")
  void shouldExportSalesCsv() {
    LocalDate day = LocalDate.of(2026, 12, 10);
    when(storeCatalogRepository.findAll())
        .thenReturn(
            List.of(
                StoreCatalogProjection.builder()
                    .storeUid(STORE_1)
                    .storeName("Boulangerie Le Moulin Doré")
                    .category("Boulangerie")
                    .status("ACTIVE")
                    .syncedAt(Instant.now())
                    .build()));
    when(vfpSegmentRepository.findByMetricDateBetween(day, day))
        .thenReturn(
            List.of(
                StoreVfpSegmentDailyMetric.builder()
                    .storeUid(STORE_1)
                    .metricDate(day)
                    .vfpStatus("VFP")
                    .channel("CLICK_AND_COLLECT")
                    .revenueEur(new BigDecimal("145.50"))
                    .txCount(7)
                    .updatedAt(Instant.now())
                    .build()));
    when(giftRepository.findByMetricDateBetween(day, day))
        .thenReturn(
            List.of(
                StoreGiftRedemptionDailyMetric.builder()
                    .storeUid(STORE_1)
                    .metricDate(day)
                    .giftUid(GIFT_1)
                    .giftName("Croissant Pur Beurre")
                    .quantityRedeemed(3)
                    .pointsCostTotal(45)
                    .marketValueEur(new BigDecimal("4.20"))
                    .updatedAt(Instant.now())
                    .build()));
    when(pointsRepository.findByMetricDateBetween(day, day))
        .thenReturn(
            List.of(
                StorePointsDailyMetric.builder()
                    .storeUid(STORE_1)
                    .metricDate(day)
                    .sourceType("CLICK_AND_COLLECT")
                    .pointsEarned(new BigDecimal("145.5"))
                    .pointsRedeemed(new BigDecimal("45.0"))
                    .earnTxCount(7)
                    .redeemTxCount(3)
                    .updatedAt(Instant.now())
                    .build()));

    byte[] bytes = service.exportCsv("SALES", day, day, ";");
    String csv = new String(bytes, StandardCharsets.UTF_8);

    assertThat(csv)
        .startsWith(
            "\uFEFFdate;montant_eur;categorie_magasin;statut_vfp;categorie_partenaire;cadeau;type_vente;points_gagnes");
    assertThat(csv)
        .contains(
            "2026-12-10;145.50;Boulangerie;VFP;Boulangerie;Croissant Pur Beurre;Click & Collect;145.5");
  }

  @Test
  @DisplayName("Should export anonymized users CSV with comma separator and zero PII")
  void shouldExportAnonymizedUsersCsv() {
    LocalDate from = LocalDate.of(2026, 12, 1);
    LocalDate to = LocalDate.of(2026, 12, 14);
    when(usersServiceClient.fetchAnonymizedProfiles())
        .thenReturn(
            List.of(new AnonymizedUserProfileDto("hash-1", "26-35 ans", "ACTIVE", "CLIENT")));
    when(salesServiceClient.fetchUserActivity(from, to))
        .thenReturn(
            List.of(
                new UserSalesActivityDto(
                    "hash-1", new BigDecimal("42.50"), LocalDate.of(2026, 12, 12))));

    byte[] bytes = service.exportCsv("USERS", from, to, ",");
    String csv = new String(bytes, StandardCharsets.UTF_8);

    assertThat(csv)
        .startsWith(
            "\uFEFFtranche_age,solde_wallet_eur,statut,categorie_utilisateur,date_dernier_achat");
    assertThat(csv).contains("26-35 ans,42.50,ACTIVE,CLIENT,2026-12-12");
    assertThat(csv).doesNotContain("hash-1");
  }

  @Test
  @DisplayName("Should export one row per shop and day with all products in a single cell")
  void shouldExportShopsCsv() {
    LocalDate day = LocalDate.of(2026, 12, 10);
    when(storeCatalogRepository.findAll())
        .thenReturn(
            List.of(
                StoreCatalogProjection.builder()
                    .storeUid(STORE_1)
                    .storeName("Boulangerie Le Moulin Doré")
                    .category("Boulangerie")
                    .status("ACTIVE")
                    .syncedAt(Instant.now())
                    .build()));
    when(revenueRepository.findByMetricDateBetween(day, day))
        .thenReturn(
            List.of(
                StoreRevenueDailyMetric.builder()
                    .storeUid(STORE_1)
                    .metricDate(day)
                    .channel("CLICK_AND_COLLECT")
                    .revenueEur(new BigDecimal("100.00"))
                    .txCount(4)
                    .updatedAt(Instant.now())
                    .build(),
                StoreRevenueDailyMetric.builder()
                    .storeUid(STORE_1)
                    .metricDate(day)
                    .channel("PHYSICAL")
                    .revenueEur(new BigDecimal("45.50"))
                    .txCount(3)
                    .updatedAt(Instant.now())
                    .build()));
    when(productRepository.findByMetricDateBetween(day, day))
        .thenReturn(
            List.of(
                StoreProductDailyMetric.builder()
                    .storeUid(STORE_1)
                    .metricDate(day)
                    .productName("Baguette")
                    .quantitySold(12)
                    .revenueEur(new BigDecimal("15.60"))
                    .updatedAt(Instant.now())
                    .build(),
                StoreProductDailyMetric.builder()
                    .storeUid(STORE_1)
                    .metricDate(day)
                    .productName("Croissant")
                    .quantitySold(5)
                    .revenueEur(new BigDecimal("6.50"))
                    .updatedAt(Instant.now())
                    .build()));
    when(giftRepository.findByMetricDateBetween(day, day))
        .thenReturn(
            List.of(
                StoreGiftRedemptionDailyMetric.builder()
                    .storeUid(STORE_1)
                    .metricDate(day)
                    .giftUid(GIFT_1)
                    .giftName("Café offert")
                    .quantityRedeemed(2)
                    .pointsCostTotal(30)
                    .marketValueEur(new BigDecimal("3.00"))
                    .updatedAt(Instant.now())
                    .build()));
    when(pointsRepository.findByMetricDateBetween(day, day))
        .thenReturn(
            List.of(
                StorePointsDailyMetric.builder()
                    .storeUid(STORE_1)
                    .metricDate(day)
                    .sourceType("PHYSICAL")
                    .pointsEarned(new BigDecimal("145.5"))
                    .pointsRedeemed(new BigDecimal("30.0"))
                    .earnTxCount(7)
                    .redeemTxCount(2)
                    .updatedAt(Instant.now())
                    .build()));

    byte[] bytes = service.exportCsv("SHOPS", day, day, ";");
    String csv = new String(bytes, StandardCharsets.UTF_8);

    assertThat(csv)
        .startsWith(
            "\uFEFFdate;magasin;categorie_magasin;ca_click_and_collect_eur;nb_ventes_click_and_collect;ca_physique_eur;nb_ventes_physique;ca_total_eur;points_fidelite_distribues_transactions;produits_vendus;cadeaux_offerts;points_cadeaux_recoltes");
    assertThat(csv)
        .contains(
            "2026-12-10;Boulangerie Le Moulin Doré;Boulangerie;100.00;4;45.50;3;145.50;145.5;Baguette x12 | Croissant x5;Café offert x2;30");
    assertThat(csv.trim().split("\\r?\\n")).hasSize(2);
  }

  @Test
  @DisplayName(
      "Should export raw transactions CSV with one row per store sharing the same transaction_reference")
  void shouldExportRawTransactionsCsv() {
    LocalDate day = LocalDate.of(2026, 12, 10);
    UUID store2 = UUID.fromString("22222222-2222-2222-2222-222222222222");
    when(storeCatalogRepository.findAll())
        .thenReturn(
            List.of(
                StoreCatalogProjection.builder()
                    .storeUid(STORE_1)
                    .storeName("Boulangerie Le Moulin Doré")
                    .build(),
                StoreCatalogProjection.builder()
                    .storeUid(store2)
                    .storeName("Fromagerie Saint-Germain")
                    .build()));
    when(salesServiceClient.fetchRawTransactions(day, day, "Bearer admin-jwt"))
        .thenReturn(
            List.of(
                new RawTransactionDto(
                    "CMD-2026-001",
                    Instant.parse("2026-12-10T10:15:30Z"),
                    "CLICK_AND_COLLECT",
                    STORE_1,
                    "Boulangerie Le Moulin Doré",
                    new BigDecimal("18.50"),
                    "EUR",
                    3,
                    0,
                    BigDecimal.ZERO,
                    "ONLINE",
                    "PAID",
                    "hash-user-1"),
                new RawTransactionDto(
                    "CMD-2026-001",
                    Instant.parse("2026-12-10T10:15:30Z"),
                    "CLICK_AND_COLLECT",
                    store2,
                    "Fromagerie Saint-Germain",
                    new BigDecimal("24.00"),
                    "EUR",
                    2,
                    50,
                    BigDecimal.ZERO,
                    "ONLINE",
                    "PAID",
                    "hash-user-1")));

    byte[] bytes = service.exportCsv("TRANSACTIONS", day, day, ";", "Bearer admin-jwt");
    String csv = new String(bytes, StandardCharsets.UTF_8);

    assertThat(csv)
        .startsWith(
            "\uFEFFtransaction_reference;timestamp_utc;channel;store_uid;store_name;amount_eur;currency;items_count;points_cost;points_earned;payment_method;status;user_hash");
    assertThat(csv)
        .contains(
            "CMD-2026-001;2026-12-10T10:15:30Z;CLICK_AND_COLLECT;"
                + STORE_1
                + ";Boulangerie Le Moulin Doré;18.50;EUR;3;0;0.0;ONLINE;PAID;hash-user-1");
    assertThat(csv)
        .contains(
            "CMD-2026-001;2026-12-10T10:15:30Z;CLICK_AND_COLLECT;"
                + store2
                + ";Fromagerie Saint-Germain;24.00;EUR;2;50;0.0;ONLINE;PAID;hash-user-1");
    assertThat(csv.trim().split("\\r?\\n")).hasSize(3);
  }
}
