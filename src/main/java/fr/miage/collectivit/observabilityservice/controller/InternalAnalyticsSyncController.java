package fr.miage.collectivit.observabilityservice.controller;

import fr.miage.collectivit.observabilityservice.security.RequiresRole;
import fr.miage.collectivit.observabilityservice.service.AnalyticsSyncService;
import fr.miage.collectivit.observabilityservice.service.AnalyticsSyncService.SyncResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administrative endpoint allowing an explicit resynchronization of Store and Loyalty projections
 * (useful immediately after running JDD seed scripts in dev/staging - SLE-63 / SLE-312).
 */
@RestController
@RequestMapping("/v1/observability/internal")
@RequiredArgsConstructor
@Tag(
    name = "Internal Analytics Sync",
    description = "Synchronisation manuelle des projections Store et Loyalty (Admin)")
public class InternalAnalyticsSyncController {

  private final AnalyticsSyncService analyticsSyncService;

  @PostMapping("/sync")
  @RequiresRole("ADMIN")
  @Operation(
      summary = "Déclencher une resynchronisation complète Store & Loyalty",
      description =
          "Rafraîchit le référentiel des commerces depuis Store-Service et réconcilie les agrégats "
              + "journaliers anonymisés depuis Loyalty-Service.")
  public ResponseEntity<SyncResult> triggerSync() {
    return ResponseEntity.ok(analyticsSyncService.syncAll());
  }
}
