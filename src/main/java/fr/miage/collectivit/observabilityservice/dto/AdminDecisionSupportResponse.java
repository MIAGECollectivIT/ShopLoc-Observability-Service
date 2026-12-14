package fr.miage.collectivit.observabilityservice.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Response payload for the Admin Decision Support Dashboard (SLE-65). */
public record AdminDecisionSupportResponse(
    LocalDate from,
    LocalDate to,
    String category,
    List<String> availableCategories,
    ChannelSummary channelSummary,
    List<ChannelEvolutionPoint> channelEvolutionSeries,
    List<TopProductItem> topProducts,
    List<TopGiftItem> topGifts,
    List<TopMerchantItem> topMerchants) {

  public record ChannelSummary(
      BigDecimal clickAndCollectRevenueEur,
      long clickAndCollectTx,
      BigDecimal clickAndCollectSharePercent,
      BigDecimal physicalRevenueEur,
      long physicalTx,
      BigDecimal physicalSharePercent,
      BigDecimal totalRevenueEur,
      long totalTransactions,
      long totalGiftsRedeemed,
      BigDecimal totalGiftsValueEur,
      long activeContributingStores) {}

  public record ChannelEvolutionPoint(
      LocalDate date,
      BigDecimal clickAndCollectRevenueEur,
      BigDecimal physicalRevenueEur,
      long clickAndCollectTx,
      long physicalTx) {}

  public record TopProductItem(
      String productName,
      UUID storeUid,
      String storeName,
      String category,
      long quantitySold,
      BigDecimal revenueEur) {}

  public record TopGiftItem(
      UUID giftUid,
      String giftName,
      long quantityRedeemed,
      long pointsCostTotal,
      BigDecimal marketValueEur) {}

  public record TopMerchantItem(
      UUID storeUid,
      String storeName,
      String category,
      BigDecimal totalRevenueEur,
      BigDecimal clickAndCollectRevenueEur,
      BigDecimal physicalRevenueEur,
      BigDecimal pointsEarned,
      BigDecimal pointsRedeemed,
      long giftsRedeemedCount,
      BigDecimal giftsValueEur) {}
}

