package fr.miage.collectivit.observabilityservice.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import fr.miage.collectivit.observabilityservice.client.LoyaltyServiceClient;
import fr.miage.collectivit.observabilityservice.client.LoyaltyServiceClient.StoreLoyaltyRateDto;
import fr.miage.collectivit.observabilityservice.entity.StoreCatalogProjection;
import fr.miage.collectivit.observabilityservice.entity.StorePointsDailyMetric;
import fr.miage.collectivit.observabilityservice.repository.StoreCatalogProjectionRepository;
import fr.miage.collectivit.observabilityservice.repository.StorePointsDailyMetricRepository;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@DisplayName("StoreBenchmarkController Security & Anonymization Integration Tests (SLE-63)")
class StoreBenchmarkIntegrationTest {

  private static final String TEST_SECRET =
      "dGhpc2lzYXZlcnlzZWNyZXRqd3R1c2Vyc3NlcnZpY2VrZXkxMjM0NTY=";
  private static final UUID OWNER_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
  private static final UUID OWNER_B = UUID.fromString("22222222-2222-2222-2222-222222222222");
  private static final UUID STORE_A = UUID.fromString("aaaaaaaa-1111-1111-1111-111111111111");
  private static final UUID STORE_PEER = UUID.fromString("bbbbbbbb-2222-2222-2222-222222222222");
  private static final UUID STORE_SOLO = UUID.fromString("cccccccc-3333-3333-3333-333333333333");

  @Autowired private WebApplicationContext webApplicationContext;
  @Autowired private StoreCatalogProjectionRepository storeCatalogRepository;
  @Autowired private StorePointsDailyMetricRepository dailyMetricRepository;
  @MockitoBean private LoyaltyServiceClient loyaltyServiceClient;

  private MockMvc mockMvc;
  private SecretKey signingKey;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).build();
    signingKey = Keys.hmacShaKeyFor(Base64.getDecoder().decode(TEST_SECRET));
    dailyMetricRepository.deleteAll();
    storeCatalogRepository.deleteAll();

    Instant now = Instant.now();
    LocalDate today = LocalDate.now(ZoneOffset.UTC);

    storeCatalogRepository.save(
        StoreCatalogProjection.builder()
            .storeUid(STORE_A)
            .category("Alimentation")
            .status(StoreCatalogProjection.STATUS_ACTIVE)
            .ownerUid(OWNER_A)
            .syncedAt(now)
            .build());
    storeCatalogRepository.save(
        StoreCatalogProjection.builder()
            .storeUid(STORE_PEER)
            .category("Alimentation")
            .status(StoreCatalogProjection.STATUS_ACTIVE)
            .ownerUid(OWNER_B)
            .syncedAt(now)
            .build());
    storeCatalogRepository.save(
        StoreCatalogProjection.builder()
            .storeUid(STORE_SOLO)
            .category("Restauration")
            .status(StoreCatalogProjection.STATUS_ACTIVE)
            .ownerUid(OWNER_A)
            .syncedAt(now)
            .build());

    dailyMetricRepository.save(
        StorePointsDailyMetric.builder()
            .storeUid(STORE_A)
            .metricDate(today.minusDays(2))
            .sourceType("PHYSICAL_PAYMENT")
            .pointsEarned(new BigDecimal("120.0"))
            .pointsRedeemed(new BigDecimal("40.0"))
            .earnTxCount(6)
            .redeemTxCount(2)
            .updatedAt(now)
            .build());
    dailyMetricRepository.save(
        StorePointsDailyMetric.builder()
            .storeUid(STORE_PEER)
            .metricDate(today.minusDays(2))
            .sourceType("PHYSICAL_PAYMENT")
            .pointsEarned(new BigDecimal("80.0"))
            .pointsRedeemed(new BigDecimal("20.0"))
            .earnTxCount(4)
            .redeemTxCount(1)
            .updatedAt(now)
            .build());
  }

  private String generateToken(UUID userId, String role) {
    long now = System.currentTimeMillis();
    return Jwts.builder()
        .id(UUID.randomUUID().toString())
        .subject(userId.toString())
        .issuer("shoploc-auth-service")
        .issuedAt(new Date(now))
        .expiration(new Date(now + 3600000))
        .claim("userId", userId.toString())
        .claim("email", "user@shoploc.fr")
        .claim("role", role)
        .signWith(signingKey)
        .compact();
  }

  @Test
  @DisplayName("GET benchmark without JWT -> 401 Unauthorized")
  void shouldRejectWithoutToken() throws Exception {
    mockMvc
        .perform(get("/v1/observability/stores/{storeUid}/benchmark", STORE_A))
        .andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("GET benchmark as CLIENT -> 403 Forbidden")
  void shouldRejectClientRole() throws Exception {
    String token = generateToken(UUID.randomUUID(), "CLIENT");
    mockMvc
        .perform(
            get("/v1/observability/stores/{storeUid}/benchmark", STORE_A)
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden());
  }

  @Test
  @DisplayName("GET benchmark as non-owner MERCHANT -> 403 Forbidden")
  void shouldRejectOtherMerchant() throws Exception {
    String token = generateToken(OWNER_B, "MERCHANT");
    mockMvc
        .perform(
            get("/v1/observability/stores/{storeUid}/benchmark", STORE_A)
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden());
  }

  @Test
  @DisplayName("GET benchmark as owner MERCHANT -> 200 OK with strictly anonymized payload")
  void shouldReturnAnonymizedBenchmarkForOwner() throws Exception {
    when(loyaltyServiceClient.fetchStoreLoyaltyRate(STORE_A))
        .thenReturn(new StoreLoyaltyRateDto(new BigDecimal("2.50"), new BigDecimal("1.0")));
    String token = generateToken(OWNER_A, "MERCHANT");
    MvcResult result =
        mockMvc
            .perform(
                get("/v1/observability/stores/{storeUid}/benchmark?period=30d", STORE_A)
                    .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.available").value(true))
            .andExpect(jsonPath("$.category").value("Alimentation"))
            .andExpect(jsonPath("$.comparisonScope").value("OWN_CATEGORY"))
            .andExpect(jsonPath("$.comparisonCategory").value("Alimentation"))
            .andExpect(jsonPath("$.availableCategories[0]").value("Alimentation"))
            .andExpect(jsonPath("$.sectorStoreCount").value(2))
            .andExpect(jsonPath("$.loyaltyRate.euroAmount").value(2.5))
            .andExpect(jsonPath("$.loyaltyRate.pointsReward").value(1.0))
            .andExpect(jsonPath("$.storeMetrics.pointsEarned").value(120.0))
            .andExpect(jsonPath("$.storeMetrics.pointsEarnedEuroValue").value(300.0))
            .andExpect(jsonPath("$.sectorAverage.pointsEarned").value(100.0))
            .andExpect(jsonPath("$.storeMetrics.pointsRedeemed").value(40.0))
            .andExpect(jsonPath("$.storeMetrics.pointsRedeemedEuroValue").value(100.0))
            .andExpect(jsonPath("$.sectorAverage.pointsRedeemed").value(30.0))
            .andReturn();

    String jsonBody = result.getResponse().getContentAsString();
    assertThat(jsonBody).doesNotContain(STORE_PEER.toString());
    assertThat(jsonBody).doesNotContain(OWNER_B.toString());
    assertThat(jsonBody).doesNotContain("user@shoploc.fr");
  }

  @Test
  @DisplayName("GET benchmark for singleton category -> 200 OK with available=false (CA3)")
  void shouldDisableBenchmarkForSoloCategory() throws Exception {
    String token = generateToken(OWNER_A, "MERCHANT");
    mockMvc
        .perform(
            get("/v1/observability/stores/{storeUid}/benchmark?period=90d", STORE_SOLO)
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.available").value(false))
        .andExpect(jsonPath("$.unavailableReason").value("INSUFFICIENT_SECTOR_PEERS"))
        .andExpect(jsonPath("$.comparisonScope").value("OWN_CATEGORY"))
        .andExpect(jsonPath("$.availableCategories[0]").value("Alimentation"))
        .andExpect(jsonPath("$.sectorStoreCount").value(1))
        .andExpect(jsonPath("$.sectorAverage").doesNotExist());
  }

  @Test
  @DisplayName(
      "GET benchmark with comparisonCategory=ALL -> 200 OK comparing against all active stores")
  void shouldCompareAgainstAllActiveStores() throws Exception {
    when(loyaltyServiceClient.fetchStoreLoyaltyRate(STORE_SOLO))
        .thenReturn(StoreLoyaltyRateDto.defaultRate());
    String token = generateToken(OWNER_A, "MERCHANT");
    mockMvc
        .perform(
            get(
                    "/v1/observability/stores/{storeUid}/benchmark?period=30d&comparisonCategory=ALL",
                    STORE_SOLO)
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.available").value(true))
        .andExpect(jsonPath("$.category").value("Restauration"))
        .andExpect(jsonPath("$.comparisonScope").value("ALL"))
        .andExpect(jsonPath("$.comparisonCategory").doesNotExist())
        .andExpect(jsonPath("$.sectorStoreCount").value(3));
  }
}
