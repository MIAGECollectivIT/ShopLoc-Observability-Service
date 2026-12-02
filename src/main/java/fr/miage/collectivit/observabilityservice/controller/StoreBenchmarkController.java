package fr.miage.collectivit.observabilityservice.controller;

import fr.miage.collectivit.observabilityservice.dto.BenchmarkPeriod;
import fr.miage.collectivit.observabilityservice.dto.StoreBenchmarkResponse;
import fr.miage.collectivit.observabilityservice.security.JwtAuthInterceptor;
import fr.miage.collectivit.observabilityservice.security.RequiresRole;
import fr.miage.collectivit.observabilityservice.service.BenchmarkService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST controller exposing the anonymized merchant sector loyalty benchmark (SLE-63 / SLE-314). */
@RestController
@RequestMapping("/v1/observability/stores")
@RequiredArgsConstructor
@Tag(
    name = "Merchant Sector Benchmark",
    description = "Benchmark comparatif anonymisé par typologie de commerce (SLE-63)")
public class StoreBenchmarkController {

  private final BenchmarkService benchmarkService;

  @GetMapping("/{storeUid}/benchmark")
  @RequiresRole({"MERCHANT", "ADMIN"})
  @Operation(
      summary = "Consulter le benchmark comparatif anonymisé d'un commerce",
      description =
          "Compare la distribution (EARN) et l'utilisation (REDEEM) de points du commerce aux "
              + "moyennes anonymisées des commerces actifs de sa typologie, d'une autre typologie "
              + "ou de l'ensemble du réseau (comparisonCategory=ALL). "
              + "Automatiquement désactivé si le périmètre de comparaison compte moins de deux "
              + "établissements actifs.")
  @ApiResponse(
      responseCode = "200",
      description = "Benchmark calculé (ou désactivé si périmètre insuffisant)")
  @ApiResponse(responseCode = "401", description = "Authentification JWT requise")
  @ApiResponse(
      responseCode = "403",
      description = "Accès réservé au propriétaire du commerce ou à un administrateur")
  @ApiResponse(responseCode = "404", description = "Commerce introuvable")
  public ResponseEntity<StoreBenchmarkResponse> getStoreBenchmark(
      @PathVariable UUID storeUid,
      @Parameter(description = "Période d'analyse : 30d, 90d, 180d, 365d")
          @RequestParam(required = false, defaultValue = "90d")
          String period,
      @Parameter(
              description =
                  "Périmètre de comparaison : omis/vide (typologie du commerce), 'ALL' (ensemble "
                      + "des commerces), ou nom d'une typologie de commerce")
          @RequestParam(required = false)
          String comparisonCategory,
      HttpServletRequest request) {
    BenchmarkPeriod parsedPeriod = BenchmarkPeriod.fromQueryParam(period);
    String callerUserId = (String) request.getAttribute(JwtAuthInterceptor.ATTR_USER_ID);
    String callerRole = (String) request.getAttribute(JwtAuthInterceptor.ATTR_USER_ROLE);
    return ResponseEntity.ok(
        benchmarkService.getStoreBenchmark(
            storeUid, parsedPeriod, comparisonCategory, callerUserId, callerRole));
  }
}
