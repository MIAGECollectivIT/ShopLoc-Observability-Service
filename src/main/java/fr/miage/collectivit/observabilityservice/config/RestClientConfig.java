package fr.miage.collectivit.observabilityservice.config;

import java.net.http.HttpClient;
import java.time.Duration;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Shared {@link RestClient.Builder} configuration enforcing explicit connect/read timeouts and
 * propagating the {@code X-Correlation-ID} header across synchronous inter-service HTTP calls.
 */
@Configuration
public class RestClientConfig {

  @Bean
  @Scope("prototype")
  @ConditionalOnMissingBean
  @SuppressWarnings("PMD.CloseResource")
  public RestClient.Builder restClientBuilder(
      @Value("${spring.http.client.connect-timeout:3s}") Duration connectTimeout,
      @Value("${spring.http.client.read-timeout:5s}") Duration readTimeout) {
    JdkClientHttpRequestFactory requestFactory =
        new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(connectTimeout).build());
    requestFactory.setReadTimeout(readTimeout);
    return RestClient.builder()
        .requestFactory(requestFactory)
        .requestInterceptor(
            (request, body, execution) -> {
              String correlationId = MDC.get(CorrelationIdFilter.CORRELATION_ID_MDC_KEY);
              if (correlationId != null
                  && !correlationId.isBlank()
                  && !request
                      .getHeaders()
                      .containsHeader(CorrelationIdFilter.CORRELATION_ID_HEADER)) {
                request.getHeaders().add(CorrelationIdFilter.CORRELATION_ID_HEADER, correlationId);
              }
              return execution.execute(request, body);
            });
  }
}
