package fr.miage.collectivit.observabilityservice.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import fr.miage.collectivit.observabilityservice.security.ServiceTokenProvider;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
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
 * Internal HTTP client querying Store Service for store categories, statuses, and ownership
 * metadata (SLE-63 / SLE-312).
 */
@Slf4j
@Component
@SuppressWarnings("PMD.LawOfDemeter")
public class StoreServiceClient {

  private static final String BEARER_PREFIX = "Bearer ";
  private static final int CONNECT_TIMEOUT_SECONDS = 2;
  private static final int READ_TIMEOUT_SECONDS = 4;

  private final RestClient restClient;
  private final ServiceTokenProvider serviceTokenProvider;

  @Autowired
  public StoreServiceClient(
      RestClient.Builder restClientBuilder,
      @Value("${services.store.url:http://store-service:8080}") String storeServiceUrl,
      @Autowired(required = false) ServiceTokenProvider serviceTokenProvider) {
    this(restClientBuilder.baseUrl(storeServiceUrl).build(), serviceTokenProvider);
  }

  public StoreServiceClient(String storeServiceUrl, ServiceTokenProvider serviceTokenProvider) {
    this(
        RestClient.builder()
            .baseUrl(storeServiceUrl)
            .requestFactory(createRequestFactory())
            .build(),
        serviceTokenProvider);
  }

  StoreServiceClient(RestClient restClient, ServiceTokenProvider serviceTokenProvider) {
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

  public List<StoreCatalogItemDto> fetchAllStoresIncludingRevoked() {
    try {
      String token = resolveServiceToken();
      List<StoreCatalogItemDto> stores =
          restClient
              .get()
              .uri("/v1/stores?includeRevoked=true")
              .headers(headers -> applyAuthHeader(headers, token))
              .retrieve()
              .body(new ParameterizedTypeReference<>() {});
      return stores != null ? stores : List.of();
    } catch (RestClientException ex) {
      if (log.isWarnEnabled()) {
        log.warn("Unable to fetch store catalog from Store Service: {}", ex.getMessage());
      }
      return List.of();
    }
  }

  public Optional<StoreCatalogItemDto> fetchStoreByUid(UUID storeUid) {
    try {
      String token = resolveServiceToken();
      StoreCatalogItemDto store =
          restClient
              .get()
              .uri("/v1/stores/{storeUid}", storeUid)
              .headers(headers -> applyAuthHeader(headers, token))
              .retrieve()
              .body(StoreCatalogItemDto.class);
      return Optional.ofNullable(store);
    } catch (RestClientException ex) {
      if (log.isWarnEnabled()) {
        log.warn("Unable to fetch store {} from Store Service: {}", storeUid, ex.getMessage());
      }
      return Optional.empty();
    }
  }

  private String resolveServiceToken() {
    if (serviceTokenProvider == null) {
      return "";
    }
    return serviceTokenProvider.generateServiceToken();
  }

  private void applyAuthHeader(HttpHeaders headers, String token) {
    if (token != null && !token.isBlank()) {
      headers.set(HttpHeaders.AUTHORIZATION, BEARER_PREFIX + token);
    }
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record StoreCatalogItemDto(
      UUID uid, String name, String category, String status, UUID ownerUid) {}
}
