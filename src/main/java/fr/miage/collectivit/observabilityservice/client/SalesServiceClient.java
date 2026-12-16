package fr.miage.collectivit.observabilityservice.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import fr.miage.collectivit.observabilityservice.security.ServiceTokenProvider;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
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
 * Internal HTTP client querying Sales Service for anonymized daily product sales aggregates during
 * scheduled reconciliation (SLE-65).
 */
@Slf4j
@Component
@SuppressWarnings("PMD.LawOfDemeter")
public class SalesServiceClient {

  private static final String BEARER_PREFIX = "Bearer ";
  private static final int CONNECT_TIMEOUT_SECONDS = 2;
  private static final int READ_TIMEOUT_SECONDS = 5;

  private final RestClient restClient;
  private final ServiceTokenProvider serviceTokenProvider;

  @Autowired
  public SalesServiceClient(
      RestClient.Builder restClientBuilder,
      @Value("${services.sales.url:http://sales-service:8080}") String salesServiceUrl,
      @Autowired(required = false) ServiceTokenProvider serviceTokenProvider) {
    this(restClientBuilder.baseUrl(salesServiceUrl).build(), serviceTokenProvider);
  }

  public SalesServiceClient(String salesServiceUrl, ServiceTokenProvider serviceTokenProvider) {
    this(
        RestClient.builder()
            .baseUrl(salesServiceUrl)
            .requestFactory(createRequestFactory())
            .build(),
        serviceTokenProvider);
  }

  SalesServiceClient(RestClient restClient, ServiceTokenProvider serviceTokenProvider) {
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

  public List<SalesDailyProductDto> fetchDailyProductSales(LocalDate from, LocalDate to) {
    try {
      String token =
          serviceTokenProvider != null ? serviceTokenProvider.generateServiceToken() : "";
      List<SalesDailyProductDto> rows =
          restClient
              .get()
              .uri(
                  uriBuilder ->
                      uriBuilder
                          .path("/v1/sales/internal/stats/products-by-store")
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
        log.warn("Unable to fetch daily product stats from Sales Service: {}", ex.getMessage());
      }
      return List.of();
    }
  }

  public List<UserSalesActivityDto> fetchUserActivity(LocalDate from, LocalDate to) {
    return fetchUserActivity(from, to, null);
  }

  public List<RawTransactionDto> fetchRawTransactions(
      LocalDate from, LocalDate to, String authorizationHeader) {
    try {
      String authValue = resolveAuthHeader(authorizationHeader);
      List<RawTransactionDto> rows =
          restClient
              .get()
              .uri(
                  uriBuilder ->
                      uriBuilder
                          .path("/v1/sales/internal/stats/raw-transactions")
                          .queryParam("from", from.toString())
                          .queryParam("to", to.toString())
                          .build())
              .headers(
                  headers -> {
                    if (authValue != null && !authValue.isBlank()) {
                      headers.set(HttpHeaders.AUTHORIZATION, authValue);
                    }
                  })
              .retrieve()
              .body(new ParameterizedTypeReference<>() {});
      return rows != null ? rows : List.of();
    } catch (RestClientException ex) {
      if (log.isWarnEnabled()) {
        log.warn("Unable to fetch raw transactions from Sales Service: {}", ex.getMessage());
      }
      return List.of();
    }
  }

  public List<UserSalesActivityDto> fetchUserActivity(
      LocalDate from, LocalDate to, String authorizationHeader) {
    try {
      String authValue = resolveAuthHeader(authorizationHeader);
      List<UserSalesActivityDto> rows =
          restClient
              .get()
              .uri(
                  uriBuilder ->
                      uriBuilder
                          .path("/v1/sales/internal/stats/user-activity")
                          .queryParam("from", from.toString())
                          .queryParam("to", to.toString())
                          .build())
              .headers(
                  headers -> {
                    if (authValue != null && !authValue.isBlank()) {
                      headers.set(HttpHeaders.AUTHORIZATION, authValue);
                    }
                  })
              .retrieve()
              .body(new ParameterizedTypeReference<>() {});
      return rows != null ? rows : List.of();
    } catch (RestClientException ex) {
      if (log.isWarnEnabled()) {
        log.warn("Unable to fetch user activity stats from Sales Service: {}", ex.getMessage());
      }
      return List.of();
    }
  }

  private String resolveAuthHeader(String authorizationHeader) {
    if (authorizationHeader != null && !authorizationHeader.isBlank()) {
      return authorizationHeader;
    }
    String token = serviceTokenProvider != null ? serviceTokenProvider.generateServiceToken() : "";
    return token != null && !token.isBlank() ? BEARER_PREFIX + token : "";
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record UserSalesActivityDto(
      String userHash, BigDecimal walletBalanceEur, LocalDate lastPurchaseDate) {}

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record SalesDailyProductDto(
      UUID storeUid,
      LocalDate metricDate,
      UUID productUid,
      String productName,
      long quantitySold,
      BigDecimal revenueEur) {}

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record RawTransactionDto(
      String transactionReference,
      Instant timestampUtc,
      String channel,
      UUID storeUid,
      String storeName,
      BigDecimal amountEur,
      String currency,
      int itemsCount,
      int pointsCost,
      BigDecimal pointsEarned,
      String paymentMethod,
      String status,
      String userHash) {}
}
