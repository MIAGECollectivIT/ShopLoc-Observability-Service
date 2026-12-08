package fr.miage.collectivit.observabilityservice.dto;

import java.util.Locale;
import java.util.Map;

/** Supported lookback periods for the private merchant profitability dashboard (SLE-62). */
public enum ProfitabilityPeriod {
  MONTH("month", 30),
  QUARTER("quarter", 90),
  HALF_YEAR("180d", 180),
  YEAR("year", 365);

  private static final Map<String, ProfitabilityPeriod> ALIASES =
      Map.of(
          "month", MONTH,
          "30d", MONTH,
          "quarter", QUARTER,
          "90d", QUARTER,
          "180d", HALF_YEAR,
          "semester", HALF_YEAR,
          "year", YEAR,
          "365d", YEAR);

  private final String code;
  private final int days;

  ProfitabilityPeriod(String code, int days) {
    this.code = code;
    this.days = days;
  }

  public String getCode() {
    return code;
  }

  public int getDays() {
    return days;
  }

  public static ProfitabilityPeriod fromQueryParam(String raw) {
    if (raw == null || raw.isBlank()) {
      return MONTH;
    }
    ProfitabilityPeriod match = ALIASES.get(raw.trim().toLowerCase(Locale.ROOT));
    if (match != null) {
      return match;
    }
    throw new IllegalArgumentException(
        "Période invalide '" + raw + "'. Valeurs acceptées : month, quarter, 180d, year.");
  }
}

