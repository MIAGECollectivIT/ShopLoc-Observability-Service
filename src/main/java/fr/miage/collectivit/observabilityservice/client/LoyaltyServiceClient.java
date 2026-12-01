package fr.miage.collectivit.observabilityservice.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import fr.miage.collectivit.observabilityservice.security.ServiceTokenProvider;
import java.math.BigDecimal;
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
      @Value("${services.loyalty.url:http://loyalty-service:8080}") String loyaltyServiceUrl,
      @Autowired(required = false) ServiceTokenProvider serviceTokenProvider) {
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

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record LoyaltyDailyPointsDto(
      UUID storeUid,
      LocalDate metricDate,
      String sourceType,
      BigDecimal pointsEarned,
      BigDecimal pointsRedeemed,
      long earnTransactionCount,
      long redeemTransactionCount) {}
}
