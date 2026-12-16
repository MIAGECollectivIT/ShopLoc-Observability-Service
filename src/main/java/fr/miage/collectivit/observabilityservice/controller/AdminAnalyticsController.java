package fr.miage.collectivit.observabilityservice.controller;

import fr.miage.collectivit.observabilityservice.dto.AdminDecisionSupportResponse;
import fr.miage.collectivit.observabilityservice.dto.AdminEconomicImpactResponse;
import fr.miage.collectivit.observabilityservice.security.RequiresRole;
import fr.miage.collectivit.observabilityservice.service.AdminAnalyticsService;
import fr.miage.collectivit.observabilityservice.service.AdminCsvExportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller exposing territorial economic impact (SLE-64) and decision support (SLE-65)
 * dashboards for administrators.
 */
@RestController
@RequestMapping("/v1/observability/admin")
@RequiredArgsConstructor
@Tag(
    name = "Admin Territorial Analytics",
    description = "Tableaux de bord d'impact économique (SLE-64) et d'aide à la décision (SLE-65)")
public class AdminAnalyticsController {

  private static final int DEFAULT_DAYS = 30;

  private final AdminAnalyticsService adminAnalyticsService;
  private final AdminCsvExportService adminCsvExportService;

  @GetMapping("/economic-impact")
  @RequiresRole({"ADMIN"})
  @Operation(
      summary = "Consulter le tableau de bord d'impact économique (SLE-64)",
      description =
          "Retourne le ROI de la collectivité, le coût des avantages mobilité, le coût supporté "
              + "par les partenaires, la corrélation mobilité vs CA, la dynamique VFP et la matrice "
              + "de fréquentation.")
  @ApiResponse(responseCode = "200", description = "Indicateurs d'impact économique calculés")
  @ApiResponse(responseCode = "400", description = "Plage de dates invalide")
  @ApiResponse(responseCode = "401", description = "Authentification JWT requise")
  @ApiResponse(responseCode = "403", description = "Accès réservé aux administrateurs")
  public ResponseEntity<AdminEconomicImpactResponse> getEconomicImpact(
      @Parameter(description = "Date de début (ISO YYYY-MM-DD)")
          @RequestParam(required = false)
          @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate from,
      @Parameter(description = "Date de fin (ISO YYYY-MM-DD)")
          @RequestParam(required = false)
          @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate to,
      @Parameter(description = "Catégorie de commerce ou ALL")
          @RequestParam(required = false, defaultValue = "ALL")
          String category,
      @Parameter(description = "Statut VFP : ALL, VFP, STANDARD")
          @RequestParam(required = false, defaultValue = "ALL")
          String vfpStatus) {
    LocalDate effectiveTo = to != null ? to : LocalDate.now(ZoneOffset.UTC);
    LocalDate effectiveFrom = from != null ? from : effectiveTo.minusDays(DEFAULT_DAYS - 1);
    if (effectiveFrom.isAfter(effectiveTo)) {
      return ResponseEntity.badRequest().build();
    }
    return ResponseEntity.ok(
        adminAnalyticsService.getEconomicImpact(effectiveFrom, effectiveTo, category, vfpStatus));
  }

  @GetMapping("/decision-support")
  @RequiresRole({"ADMIN"})
  @Operation(
      summary = "Consulter le tableau de bord d'aide à la décision (SLE-65)",
      description =
          "Retourne l'évolution Click & Collect vs ventes physiques, les produits phares, les "
              + "cadeaux les plus plébiscités et le classement des commerçants contributeurs.")
  @ApiResponse(responseCode = "200", description = "Indicateurs d'aide à la décision calculés")
  @ApiResponse(responseCode = "400", description = "Plage de dates invalide")
  @ApiResponse(responseCode = "401", description = "Authentification JWT requise")
  @ApiResponse(responseCode = "403", description = "Accès réservé aux administrateurs")
  public ResponseEntity<AdminDecisionSupportResponse> getDecisionSupport(
      @Parameter(description = "Date de début (ISO YYYY-MM-DD)")
          @RequestParam(required = false)
          @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate from,
      @Parameter(description = "Date de fin (ISO YYYY-MM-DD)")
          @RequestParam(required = false)
          @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate to,
      @Parameter(description = "Catégorie de commerce ou ALL")
          @RequestParam(required = false, defaultValue = "ALL")
          String category) {
    LocalDate effectiveTo = to != null ? to : LocalDate.now(ZoneOffset.UTC);
    LocalDate effectiveFrom = from != null ? from : effectiveTo.minusDays(DEFAULT_DAYS - 1);
    if (effectiveFrom.isAfter(effectiveTo)) {
      return ResponseEntity.badRequest().build();
    }
    return ResponseEntity.ok(
        adminAnalyticsService.getDecisionSupport(effectiveFrom, effectiveTo, category));
  }

  @GetMapping(value = "/export/csv", produces = "text/csv; charset=UTF-8")
  @RequiresRole({"ADMIN"})
  @Operation(
      summary =
          "Exporter en CSV la synthèse des ventes, commerçants ou usagers anonymisés (SLE-66)",
      description =
          "Génère un fichier CSV encodé en UTF-8 (avec BOM) contenant soit la synthèse des "
              + "ventes (SALES), les ventes par commerce et par jour (SHOPS), soit les données "
              + "usagers anonymisées (USERS) sur la période demandée.")
  @ApiResponse(responseCode = "200", description = "Fichier CSV généré")
  @ApiResponse(responseCode = "400", description = "Paramètres invalides")
  @ApiResponse(responseCode = "401", description = "Authentification JWT requise")
  @ApiResponse(responseCode = "403", description = "Accès réservé aux administrateurs")
  public ResponseEntity<byte[]> exportCsv(
      @Parameter(description = "Type d'export : SALES, SHOPS, USERS ou TRANSACTIONS")
          @RequestParam(required = false, defaultValue = "SALES")
          String type,
      @Parameter(description = "Date de début (ISO YYYY-MM-DD)")
          @RequestParam(required = false)
          @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate from,
      @Parameter(description = "Date de fin (ISO YYYY-MM-DD)")
          @RequestParam(required = false)
          @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate to,
      @Parameter(description = "Séparateur CSV : ; ou ,")
          @RequestParam(required = false, defaultValue = ";")
          String separator,
      HttpServletRequest request) {
    LocalDate effectiveTo = to != null ? to : LocalDate.now(ZoneOffset.UTC);
    LocalDate effectiveFrom = from != null ? from : effectiveTo.minusDays(DEFAULT_DAYS - 1);
    if (effectiveFrom.isAfter(effectiveTo)) {
      return ResponseEntity.badRequest().build();
    }
    String normalizedType = normalizeExportType(type);
    String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
    byte[] payload =
        adminCsvExportService.exportCsv(type, effectiveFrom, effectiveTo, separator, authHeader);
    String filename =
        String.format(
            Locale.ROOT, "shoploc-%s-%s_%s.csv", normalizedType, effectiveFrom, effectiveTo);

    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.parseMediaType("text/csv; charset=UTF-8"));
    headers.setContentDisposition(ContentDisposition.attachment().filename(filename).build());
    return ResponseEntity.ok().headers(headers).body(payload);
  }

  private static String normalizeExportType(String type) {
    if (type == null) {
      return "sales";
    }
    return switch (type.trim().toUpperCase(Locale.ROOT)) {
      case "USERS" -> "users";
      case "SHOPS" -> "shops";
      case "TRANSACTIONS" -> "transactions";
      default -> "sales";
    };
  }
}
