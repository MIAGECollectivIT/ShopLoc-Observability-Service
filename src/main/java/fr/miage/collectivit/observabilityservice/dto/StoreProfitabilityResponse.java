package fr.miage.collectivit.observabilityservice.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Private merchant profitability dashboard response consolidating ShopLoc revenue, loyalty points
 * flows, and top redeemed gifts over a filtered period (SLE-62 / SLE-332).
 */
public record StoreProfitabilityResponse(
    UUID storeUid,
    String period,
    LocalDate fromDate,
    LocalDate toDate,
    RevenueSummary revenue,
    PointsSummary points,
    GiftSummary gifts,
    List<DailyProfitabilityPoint> timeSeries) {

  public record RevenueSummary(
      BigDecimal totalRevenueEur,
      BigDecimal clickAndCollectRevenueEur,
      BigDecimal physicalRevenueEur,
      long totalTransactions,
      long clickAndCollectTransactions,
      long physicalTransactions) {}

  public record PointsSummary(
      BigDecimal pointsEarned,
      BigDecimal pointsRedeemed,
      BigDecimal netPointsBalance,
      long earnTransactions,
      long redeemTransactions) {}

  public record GiftSummary(
      long totalGiftsRedeemed, BigDecimal totalMarketValueEur, List<TopGiftItem> topGifts) {}

  public record TopGiftItem(
      UUID giftUid,
      String giftName,
      long quantityRedeemed,
      long pointsCostTotal,
      BigDecimal unitMarketValueEur,
      BigDecimal totalMarketValueEur) {}

  public record DailyProfitabilityPoint(
      LocalDate date,
      BigDecimal clickAndCollectRevenueEur,
      BigDecimal physicalRevenueEur,
      BigDecimal totalRevenueEur,
      BigDecimal pointsEarned,
      BigDecimal pointsRedeemed) {}
}

