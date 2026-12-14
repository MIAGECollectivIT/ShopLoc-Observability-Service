package fr.miage.collectivit.observabilityservice.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import fr.miage.collectivit.observabilityservice.security.ServiceTokenProvider;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Internal HTTP client querying Loyalty Service for anonymized daily points aggregates during
 * bootstrap and scheduled reconciliation (SLE-63 / SLE-312).
 */
@Slf4j
@Component
@SuppressWarnings("PMD.LawOfDemeter")
public class LoyaltyServiceClient {

  private static final String BEARER_PREFIX = "Bearer ";
  private static final int CONNECT_TIMEOUT_SECONDS = 2;
  private static final int READ_TIMEOUT_SECONDS = 5;

  private final RestClient restClient;
  private final ServiceTokenProvider serviceTokenProvider;

  @Autowired
  public LoyaltyServiceClient(
      RestClient.Builder restClientBuilder,
      @Value("${services.loyalty.url:http://loyalty-service:8080}") String loyaltyServiceUrl,
      @Autowired(required = false) ServiceTokenProvider serviceTokenProvider) {
    this(restClientBuilder.baseUrl(loyaltyServiceUrl).build(), serviceTokenProvider);
  }

  public LoyaltyServiceClient(String loyaltyServiceUrl, ServiceTokenProvider serviceTokenProvider) {
    this(
        RestClient.builder()
            .baseUrl(loyaltyServiceUrl)
            .requestFactory(createRequestFactory())
            .build(),
        serviceTokenProvider);
  }

  LoyaltyServiceClient(RestClient restClient, ServiceTokenProvider serviceTokenProvider) {
    this.restClient = restClient;
    this.serviceTokenProvider = serviceTokenProvider;
  }

  @SuppressWarnings("PMD.CloseResource")
  private static ClientHttpRequestFactory createRequestFactory() {
    HttpClient httpClient =
        HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS))
            .build();
    JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
    factory.setReadTimeout(Duration.ofSeconds(READ_TIMEOUT_SECONDS));
    return factory;
  }

  public List<LoyaltyDailyPointsDto> fetchDailyPointsStats(LocalDate from, LocalDate to) {
    try {
      String token =
          serviceTokenProvider != null ? serviceTokenProvider.generateServiceToken() : "";
      List<LoyaltyDailyPointsDto> rows =
          restClient
              .get()
              .uri(
                  uriBuilder ->
                      uriBuilder
                          .path("/v1/loyalty/internal/stats/points-by-store")
                          .queryParam("from", from.toString())
                          .queryParam("to", to.toString())
                          .build())
              .headers(
                  headers -> {
                    if (token != null && !token.isBlank()) {
                      headers.set(HttpHeaders.AUTHORIZATION, BEARER_PREFIX + token);
                    }
                  })
              .retrieve()
              .body(new ParameterizedTypeReference<>() {});
      return rows != null ? rows : List.of();
    } catch (RestClientException ex) {
      if (log.isWarnEnabled()) {
        log.warn("Unable to fetch daily loyalty stats from Loyalty Service: {}", ex.getMessage());
      }
      return List.of();
    }
  }

  public StoreLoyaltyRateDto fetchStoreLoyaltyRate(UUID storeUid) {
    if (storeUid == null) {
      return StoreLoyaltyRateDto.defaultRate();
    }
    try {
      StoreLoyaltyRateDto rate =
          restClient
              .get()
              .uri("/v1/loyalty/merchants/{storeUid}/rates", storeUid)
              .retrieve()
              .body(StoreLoyaltyRateDto.class);
      if (rate != null && rate.isValid()) {
        return rate;
      }
      return StoreLoyaltyRateDto.defaultRate();
    } catch (RestClientException ex) {
      if (log.isWarnEnabled()) {
        log.warn(
            "Unable to fetch loyalty rate for store {} from Loyalty Service, falling back to default 1€ = 1pt: {}",
            storeUid,
            ex.getMessage());
      }
      return StoreLoyaltyRateDto.defaultRate();
    }
  }

  public List<MobilityBenefitDailyDto> fetchMobilityBenefits(LocalDate from, LocalDate to) {
    try {
      String token =
          serviceTokenProvider != null ? serviceTokenProvider.generateServiceToken() : "";
      List<MobilityBenefitDailyDto> rows =
          restClient
              .get()
              .uri(
                  uriBuilder ->
                      uriBuilder
                          .path("/v1/loyalty/internal/stats/mobility-benefits")
                          .queryParam("from", from.toString())
                          .queryParam("to", to.toString())
                          .build())
              .headers(
                  headers -> {
                    if (token != null && !token.isBlank()) {
                      headers.set(HttpHeaders.AUTHORIZATION, BEARER_PREFIX + token);
                    }
                  })
              .retrieve()
              .body(new ParameterizedTypeReference<>() {});
      return rows != null ? rows : List.of();
    } catch (RestClientException ex) {
      if (log.isWarnEnabled()) {
        log.warn("Unable to fetch mobility benefits from Loyalty Service: {}", ex.getMessage());
      }
      return List.of();
    }
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record MobilityBenefitDailyDto(
      LocalDate metricDate,
      String benefitType,
      long usageCount,
      BigDecimal unitCostEur,
      BigDecimal totalCostEur) {}

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record LoyaltyDailyPointsDto(
      UUID storeUid,
      LocalDate metricDate,
      String sourceType,
      BigDecimal pointsEarned,
      BigDecimal pointsRedeemed,
      long earnTransactionCount,
      long redeemTransactionCount) {}

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record StoreLoyaltyRateDto(BigDecimal euroAmount, BigDecimal pointsReward) {

    public static final BigDecimal DEFAULT_EURO_AMOUNT = new BigDecimal("1.00");
    public static final BigDecimal DEFAULT_POINTS_REWARD = new BigDecimal("1.0");

    public static StoreLoyaltyRateDto defaultRate() {
      return new StoreLoyaltyRateDto(DEFAULT_EURO_AMOUNT, DEFAULT_POINTS_REWARD);
    }

    public static StoreLoyaltyRateDto safeOrDefault(StoreLoyaltyRateDto candidate) {
      return candidate != null && candidate.isValid() ? candidate : defaultRate();
    }

    public boolean isValid() {
      return euroAmount != null
          && pointsReward != null
          && euroAmount.compareTo(BigDecimal.ZERO) > 0
          && pointsReward.compareTo(BigDecimal.ZERO) > 0;
    }

    public BigDecimal computeEuroValue(BigDecimal points) {
      if (points == null || points.compareTo(BigDecimal.ZERO) <= 0 || !isValid()) {
        return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
      }
      return points.multiply(euroAmount).divide(pointsReward, 2, RoundingMode.HALF_UP);
    }

    public BigDecimal scaledEuroAmount() {
      return (isValid() ? euroAmount : DEFAULT_EURO_AMOUNT).setScale(2, RoundingMode.HALF_UP);
    }

    public BigDecimal scaledPointsReward() {
      return (isValid() ? pointsReward : DEFAULT_POINTS_REWARD).setScale(1, RoundingMode.HALF_UP);
    }
  }
}
