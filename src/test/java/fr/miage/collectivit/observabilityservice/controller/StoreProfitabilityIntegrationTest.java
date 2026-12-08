package fr.miage.collectivit.observabilityservice.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import fr.miage.collectivit.observabilityservice.entity.StoreCatalogProjection;
import fr.miage.collectivit.observabilityservice.entity.StoreGiftRedemptionDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StorePointsDailyMetric;
import fr.miage.collectivit.observabilityservice.entity.StoreRevenueDailyMetric;
import fr.miage.collectivit.observabilityservice.repository.StoreCatalogProjectionRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreGiftRedemptionDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StorePointsDailyMetricRepository;
import fr.miage.collectivit.observabilityservice.repository.StoreRevenueDailyMetricRepository;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@DisplayName("StoreProfitabilityController Security & Analytics Integration Tests (SLE-62)")
class StoreProfitabilityIntegrationTest {

  private static final String TEST_SECRET =
      "dGhpc2lzYXZlcnlzZWNyZXRqd3R1c2Vyc3NlcnZpY2VrZXkxMjM0NTY=";
  private static final UUID OWNER_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
  private static final UUID OWNER_B = UUID.fromString("22222222-2222-2222-2222-222222222222");
  private static final UUID STORE_A = UUID.fromString("aaaaaaaa-1111-1111-1111-111111111111");
  private static final UUID GIFT_1 = UUID.fromString("99999999-1111-1111-1111-111111111111");

  @Autowired private WebApplicationContext webApplicationContext;
  @Autowired private StoreCatalogProjectionRepository storeCatalogRepository;
  @Autowired private StoreRevenueDailyMetricRepository revenueRepository;
  @Autowired private StorePointsDailyMetricRepository pointsRepository;
  @Autowired private StoreGiftRedemptionDailyMetricRepository giftRepository;

  private MockMvc mockMvc;
  private SecretKey signingKey;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).build();
    signingKey = Keys.hmacShaKeyFor(Base64.getDecoder().decode(TEST_SECRET));
    revenueRepository.deleteAll();
    pointsRepository.deleteAll();
    giftRepository.deleteAll();
    storeCatalogRepository.deleteAll();

    Instant now = Instant.now();
    LocalDate today = LocalDate.now(ZoneOffset.UTC);

    storeCatalogRepository.save(
        StoreCatalogProjection.builder()
            .storeUid(STORE_A)
            .category("Boulangerie")
            .status(StoreCatalogProjection.STATUS_ACTIVE)
            .ownerUid(OWNER_A)
            .syncedAt(now)
            .build());

    revenueRepository.save(
        StoreRevenueDailyMetric.builder()
            .storeUid(STORE_A)
            .metricDate(today)
            .channel(StoreRevenueDailyMetric.CHANNEL_CLICK_AND_COLLECT)
            .revenueEur(new BigDecimal("140.00"))
            .txCount(4)
            .updatedAt(now)
            .build());

    revenueRepository.save(
        StoreRevenueDailyMetric.builder()
            .storeUid(STORE_A)
            .metricDate(today)
            .channel(StoreRevenueDailyMetric.CHANNEL_PHYSICAL)
            .revenueEur(new BigDecimal("60.00"))
            .txCount(2)
            .updatedAt(now)
            .build());

    pointsRepository.save(
        StorePointsDailyMetric.builder()
            .storeUid(STORE_A)
            .metricDate(today)
            .sourceType("ORDER_PAID")
            .pointsEarned(new BigDecimal("200.0"))
            .pointsRedeemed(new BigDecimal("50.0"))
            .earnTxCount(4)
            .redeemTxCount(1)
            .updatedAt(now)
            .build());

    giftRepository.save(
        StoreGiftRedemptionDailyMetric.builder()
            .storeUid(STORE_A)
            .metricDate(today)
            .giftUid(GIFT_1)
            .giftName("Pain au chocolat")
            .quantityRedeemed(2)
            .pointsCostTotal(50)
            .marketValueEur(new BigDecimal("5.00"))
            .updatedAt(now)
            .build());
  }

  @Test
  @DisplayName("Returns 401 when unauthenticated")
  void shouldRejectUnauthenticated() throws Exception {
    mockMvc
        .perform(get("/v1/observability/stores/{storeUid}/profitability", STORE_A))
        .andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("Returns 403 for CLIENT role or non-owner MERCHANT")
  void shouldDenyClientAndOtherMerchant() throws Exception {
    mockMvc
        .perform(
            get("/v1/observability/stores/{storeUid}/profitability", STORE_A)
                .header("Authorization", "Bearer " + buildToken(OWNER_A.toString(), "CLIENT")))
        .andExpect(status().isForbidden());

    mockMvc
        .perform(
            get("/v1/observability/stores/{storeUid}/profitability", STORE_A)
                .header("Authorization", "Bearer " + buildToken(OWNER_B.toString(), "MERCHANT")))
        .andExpect(status().isForbidden());
  }

  @Test
  @DisplayName("Returns 400 when period query parameter is invalid")
  void shouldRejectInvalidPeriod() throws Exception {
    mockMvc
        .perform(
            get("/v1/observability/stores/{storeUid}/profitability", STORE_A)
                .param("period", "week")
                .header("Authorization", "Bearer " + buildToken(OWNER_A.toString(), "MERCHANT")))
        .andExpect(status().isBadRequest());
  }

  @Test
  @DisplayName("Returns full profitability dashboard for owner MERCHANT and ADMIN")
  void shouldReturnProfitabilityForOwnerAndAdmin() throws Exception {
    mockMvc
        .perform(
            get("/v1/observability/stores/{storeUid}/profitability", STORE_A)
                .param("period", "quarter")
                .header("Authorization", "Bearer " + buildToken(OWNER_A.toString(), "MERCHANT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.storeUid").value(STORE_A.toString()))
        .andExpect(jsonPath("$.period").value("quarter"))
        .andExpect(jsonPath("$.revenue.totalRevenueEur").value(200.00))
        .andExpect(jsonPath("$.revenue.clickAndCollectRevenueEur").value(140.00))
        .andExpect(jsonPath("$.revenue.physicalRevenueEur").value(60.00))
        .andExpect(jsonPath("$.points.pointsEarned").value(200.0))
        .andExpect(jsonPath("$.points.pointsRedeemed").value(50.0))
        .andExpect(jsonPath("$.points.netPointsBalance").value(150.0))
        .andExpect(jsonPath("$.gifts.totalGiftsRedeemed").value(2))
        .andExpect(jsonPath("$.gifts.totalMarketValueEur").value(5.00))
        .andExpect(jsonPath("$.gifts.topGifts[0].giftName").value("Pain au chocolat"))
        .andExpect(jsonPath("$.timeSeries.length()").value(90));

    mockMvc
        .perform(
            get("/v1/observability/stores/{storeUid}/profitability", STORE_A)
                .param("period", "year")
                .header("Authorization", "Bearer " + buildToken(OWNER_B.toString(), "ADMIN")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.period").value("year"))
        .andExpect(jsonPath("$.timeSeries.length()").value(365));
  }

  private String buildToken(String userId, String role) {
    return Jwts.builder()
        .id(UUID.randomUUID().toString())
        .subject(userId)
        .claim("userId", userId)
        .claim("role", role)
        .issuer("shoploc-auth-service")
        .issuedAt(new Date())
        .expiration(new Date(System.currentTimeMillis() + 60_000))
        .signWith(signingKey)
        .compact();
  }
}
