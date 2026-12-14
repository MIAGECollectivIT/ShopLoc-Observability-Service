package fr.miage.collectivit.observabilityservice.service;

import fr.miage.collectivit.observabilityservice.dto.AdminDecisionSupportResponse;
import fr.miage.collectivit.observabilityservice.dto.AdminEconomicImpactResponse;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Facade delegating territorial analytics to {@link AdminEconomicImpactService} (SLE-64) and {@link
 * AdminDecisionSupportService} (SLE-65).
 */
@Service
@RequiredArgsConstructor
public class AdminAnalyticsService {

  private final AdminEconomicImpactService economicImpactService;
  private final AdminDecisionSupportService decisionSupportService;

  public AdminEconomicImpactResponse getEconomicImpact(
      LocalDate from, LocalDate to, String category, String vfpStatus) {
    return economicImpactService.getEconomicImpact(from, to, category, vfpStatus);
  }

  public AdminDecisionSupportResponse getDecisionSupport(
      LocalDate from, LocalDate to, String category) {
    return decisionSupportService.getDecisionSupport(from, to, category);
  }
}
