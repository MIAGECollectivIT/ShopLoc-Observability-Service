package fr.miage.collectivit.observabilityservice.dto;

import java.util.Locale;

/**
 * Supported lookback windows and chart granularities for the merchant sector benchmark (SLE-63).
 */
public enum BenchmarkPeriod {
  DAYS_30("30d", 30, "DAY"),
  DAYS_90("90d", 90, "WEEK"),
  DAYS_180("180d", 180, "MONTH"),
  DAYS_365("365d", 365, "MONTH");

  private final String code;
  private final int days;
  private final String granularity;

  BenchmarkPeriod(String code, int days, String granularity) {
    this.code = code;
    this.days = days;
    this.granularity = granularity;
  }

  public String getCode() {
    return code;
  }

  public int getDays() {
    return days;
  }

  public String getGranularity() {
    return granularity;
  }

  public static BenchmarkPeriod fromQueryParam(String raw) {
    if (raw == null || raw.isBlank()) {
      return DAYS_90;
    }
    String normalized = raw.trim().toLowerCase(Locale.ROOT);
    for (BenchmarkPeriod period : values()) {
      if (period.code.equals(normalized)) {
        return period;
      }
    }
    throw new IllegalArgumentException(
        "Période invalide : '" + raw + "'. Valeurs autorisées : 30d, 90d, 180d, 365d.");
  }
}
