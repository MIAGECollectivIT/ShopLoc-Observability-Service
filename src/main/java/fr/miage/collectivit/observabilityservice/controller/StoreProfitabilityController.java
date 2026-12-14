package fr.miage.collectivit.observabilityservice.controller;

import fr.miage.collectivit.observabilityservice.dto.ProfitabilityPeriod;
import fr.miage.collectivit.observabilityservice.dto.StoreProfitabilityResponse;
import fr.miage.collectivit.observabilityservice.security.JwtAuthInterceptor;
import fr.miage.collectivit.observabilityservice.security.RequiresRole;
import fr.miage.collectivit.observabilityservice.service.ProfitabilityService;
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

/** REST controller exposing the private merchant profitability dashboard (SLE-62 / SLE-332). */
@RestController
@RequestMapping("/v1/observability/stores")
@RequiredArgsConstructor
@Tag(
    name = "Merchant Private Profitability",
    description = "Tableau de bord privé de rentabilité par commerce (SLE-62)")
public class StoreProfitabilityController {

  private final ProfitabilityService profitabilityService;

  @GetMapping("/{storeUid}/profitability")
  @RequiresRole({"MERCHANT", "ADMIN"})
  @Operation(
      summary = "Consulter le tableau de bord privé de rentabilité d'un commerce",
      description =
          "Retourne les indicateurs consolidés depuis les read-models EDA locaux : chiffre "
              + "d'affaires ShopLoc (Click & Collect et ventes physiques), balance des points "
              + "distribués (EARN) vs consommés (REDEEM), palmarès des cadeaux réclamés et "
              + "séries temporelles journalières sur la période demandée.")
  @ApiResponse(responseCode = "200", description = "Tableau de bord de rentabilité calculé")
  @ApiResponse(responseCode = "400", description = "Période invalide")
  @ApiResponse(responseCode = "401", description = "Authentification JWT requise")
  @ApiResponse(
      responseCode = "403",
      description = "Accès réservé au propriétaire du commerce ou à un administrateur")
  @ApiResponse(responseCode = "404", description = "Commerce introuvable")
  public ResponseEntity<StoreProfitabilityResponse> getStoreProfitability(
      @PathVariable UUID storeUid,
      @Parameter(description = "Période d'analyse : month, quarter, year")
          @RequestParam(required = false, defaultValue = "month")
          String period,
      HttpServletRequest request) {
    ProfitabilityPeriod parsedPeriod = ProfitabilityPeriod.fromQueryParam(period);
    String callerUserId = (String) request.getAttribute(JwtAuthInterceptor.ATTR_USER_ID);
    String callerRole = (String) request.getAttribute(JwtAuthInterceptor.ATTR_USER_ROLE);
    return ResponseEntity.ok(
        profitabilityService.getStoreProfitability(
            storeUid, parsedPeriod, callerUserId, callerRole));
  }
}
