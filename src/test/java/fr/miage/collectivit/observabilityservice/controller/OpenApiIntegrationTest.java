package fr.miage.collectivit.observabilityservice.controller;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest(
    properties = {"springdoc.api-docs.enabled=true", "springdoc.swagger-ui.enabled=true"})
class OpenApiIntegrationTest {

  @Autowired private WebApplicationContext webApplicationContext;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).build();
  }

  @Test
  @DisplayName("Swagger UI static page is accessible on /swagger-ui/index.html")
  void shouldServeSwaggerUiIndexHtml() throws Exception {
    mockMvc
        .perform(get("/swagger-ui/index.html"))
        .andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
        .andExpect(content().string(containsString("swagger-ui")));
  }

  @Test
  @DisplayName("OpenAPI JSON specification is valid, non-duplicated, and properly configured")
  void shouldGenerateValidOpenApiSpecification() throws Exception {
    mockMvc
        .perform(get("/v3/api-docs"))
        .andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.servers[0].url").value("/api"))
        .andExpect(jsonPath("$.servers[1].url").value(""))
        .andExpect(jsonPath("$.paths['/v1/observability/status']").exists())
        .andExpect(jsonPath("$.paths['/v1/observability/stores/{storeUid}/benchmark']").exists())
        .andExpect(
            jsonPath("$.paths['/v1/observability/stores/{storeUid}/profitability']").exists())
        .andExpect(jsonPath("$.paths['/v1/observability/internal/sync']").exists());
  }
}
