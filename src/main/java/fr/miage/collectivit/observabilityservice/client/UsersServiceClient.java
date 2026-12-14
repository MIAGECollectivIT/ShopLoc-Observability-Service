package fr.miage.collectivit.observabilityservice.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import fr.miage.collectivit.observabilityservice.security.ServiceTokenProvider;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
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
 * Internal HTTP client querying Users Service for anonymized user profile summaries (age bracket,
 * status, category) for Admin CSV export (SLE-66).
 */
@Slf4j
@Component
@SuppressWarnings("PMD.LawOfDemeter")
public class UsersServiceClient {

  private static final String BEARER_PREFIX = "Bearer ";
  private static final int CONNECT_TIMEOUT_SECONDS = 2;
  private static final int READ_TIMEOUT_SECONDS = 5;

  private final RestClient restClient;
  private final ServiceTokenProvider serviceTokenProvider;

  @Autowired
  public UsersServiceClient(
      RestClient.Builder restClientBuilder,
      @Value("${services.users.url:http://users-service:8080}") String usersServiceUrl,
      @Autowired(required = false) ServiceTokenProvider serviceTokenProvider) {
    this(restClientBuilder.baseUrl(usersServiceUrl).build(), serviceTokenProvider);
  }

  public UsersServiceClient(String usersServiceUrl, ServiceTokenProvider serviceTokenProvider) {
    this(
        RestClient.builder()
            .baseUrl(usersServiceUrl)
            .requestFactory(createRequestFactory())
            .build(),
        serviceTokenProvider);
  }

  UsersServiceClient(RestClient restClient, ServiceTokenProvider serviceTokenProvider) {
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

  public List<AnonymizedUserProfileDto> fetchAnonymizedProfiles() {
    return fetchAnonymizedProfiles(null);
  }

  public List<AnonymizedUserProfileDto> fetchAnonymizedProfiles(String authorizationHeader) {
    try {
      String authValue = resolveAuthHeader(authorizationHeader);
      List<AnonymizedUserProfileDto> rows =
          restClient
              .get()
              .uri("/v1/users/internal/stats/anonymized-profiles")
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
        log.warn("Unable to fetch anonymized profiles from Users Service: {}", ex.getMessage());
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
  public record AnonymizedUserProfileDto(
      String userHash, String ageBracket, String status, String userCategory) {}
}
