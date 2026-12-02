package fr.miage.collectivit.observabilityservice.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import fr.miage.collectivit.observabilityservice.client.LoyaltyServiceClient.StoreLoyaltyRateDto;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

@DisplayName("LoyaltyServiceClient Unit Tests (SLE-63)")
class LoyaltyServiceClientTest {

  private static final UUID STORE_UID = UUID.fromString("aaaaaaaa-1111-1111-1111-111111111111");

  private MockRestServiceServer server;
  private LoyaltyServiceClient client;

  @BeforeEach
  void setUp() {
    RestClient.Builder builder = RestClient.builder().baseUrl("http://loyalty-service:8080");
    server = MockRestServiceServer.bindTo(builder).build();
    client = new LoyaltyServiceClient(builder.build(), null);
  }

  @Test
  @DisplayName("Should fetch store loyalty rate from Loyalty Service")
  void shouldFetchStoreLoyaltyRate() {
    server
        .expect(
            requestTo("http://loyalty-service:8080/v1/loyalty/merchants/" + STORE_UID + "/rates"))
        .andExpect(method(HttpMethod.GET))
        .andRespond(
            withSuccess(
                "{\"storeUid\":\"" + STORE_UID + "\",\"euroAmount\":2.50,\"pointsReward\":1.5}",
                MediaType.APPLICATION_JSON));

    StoreLoyaltyRateDto rate = client.fetchStoreLoyaltyRate(STORE_UID);

    assertThat(rate.euroAmount()).isEqualByComparingTo("2.50");
    assertThat(rate.pointsReward()).isEqualByComparingTo("1.5");
    server.verify();
  }

  @Test
  @DisplayName(
      "Should fallback to default 1€ = 1pt rate when Loyalty Service returns invalid values")
  void shouldFallbackOnInvalidRate() {
    server
        .expect(
            requestTo("http://loyalty-service:8080/v1/loyalty/merchants/" + STORE_UID + "/rates"))
        .andExpect(method(HttpMethod.GET))
        .andRespond(
            withSuccess(
                "{\"storeUid\":\"" + STORE_UID + "\",\"euroAmount\":0,\"pointsReward\":0}",
                MediaType.APPLICATION_JSON));

    StoreLoyaltyRateDto rate = client.fetchStoreLoyaltyRate(STORE_UID);

    assertThat(rate.euroAmount()).isEqualByComparingTo("1.00");
    assertThat(rate.pointsReward()).isEqualByComparingTo("1.0");
    server.verify();
  }

  @Test
  @DisplayName("Should fallback to default 1€ = 1pt rate when Loyalty Service is unavailable")
  void shouldFallbackOnServerError() {
    server
        .expect(
            requestTo("http://loyalty-service:8080/v1/loyalty/merchants/" + STORE_UID + "/rates"))
        .andExpect(method(HttpMethod.GET))
        .andRespond(withServerError());

    StoreLoyaltyRateDto rate = client.fetchStoreLoyaltyRate(STORE_UID);

    assertThat(rate.euroAmount()).isEqualByComparingTo("1.00");
    assertThat(rate.pointsReward()).isEqualByComparingTo("1.0");
    server.verify();
  }

  @Test
  @DisplayName("Should fallback to default rate when storeUid is null")
  void shouldFallbackOnNullStoreUid() {
    StoreLoyaltyRateDto rate = client.fetchStoreLoyaltyRate(null);

    assertThat(rate.euroAmount()).isEqualByComparingTo("1.00");
    assertThat(rate.pointsReward()).isEqualByComparingTo("1.0");
  }
}
