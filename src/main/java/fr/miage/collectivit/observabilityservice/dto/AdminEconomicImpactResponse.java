package fr.miage.collectivit.observabilityservice.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Response payload for the Admin Economic Impact Dashboard (SLE-64). */
public record AdminEconomicImpactResponse(
    LocalDate from,
    LocalDate to,
    String category,
    String vfpStatus,
    List<String> availableCategories,
    Summary summary,
    List<MobilityVsRevenuePoint> mobilityVsRevenueSeries,
    VfpDynamics vfpDynamics,
    List<AttendanceMatrixRow> attendanceMatrix) {

  public record Summary(
      BigDecimal totalRevenueEur,
      long totalTransactions,
      BigDecimal averageBasketEur,
      BigDecimal mobilityCostEur,
      long parkingUsageCount,
      BigDecimal parkingCostEur,
      long transitUsageCount,
      BigDecimal transitCostEur,
      BigDecimal municipalityRoiPercent,
      BigDecimal municipalityRoiMultiplier,
      BigDecimal partnerCostEur) {}

  public record MobilityVsRevenuePoint(
      LocalDate date,
      BigDecimal revenueEur,
      BigDecimal mobilityCostEur,
      long parkingCount,
      long transitCount) {}

  public record VfpDynamics(
      BigDecimal vfpRevenueEur,
      long vfpTransactions,
      BigDecimal vfpSharePercent,
      BigDecimal standardRevenueEur,
      long standardTransactions,
      BigDecimal standardSharePercent,
      List<VfpDynamicsPoint> series) {}

  public record VfpDynamicsPoint(
      LocalDate date,
      BigDecimal vfpRevenueEur,
      BigDecimal standardRevenueEur,
      long vfpTransactions,
      long standardTransactions) {}

  public record AttendanceMatrixRow(
      String category,
      long clickAndCollectTx,
      BigDecimal clickAndCollectRevenueEur,
      long physicalTx,
      BigDecimal physicalRevenueEur,
      long totalTx,
      BigDecimal totalRevenueEur) {}
}

