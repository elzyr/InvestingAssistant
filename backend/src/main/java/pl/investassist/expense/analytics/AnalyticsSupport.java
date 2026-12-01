package pl.investassist.expense.analytics;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import pl.investassist.expense.enums.ExpenseCategory;

final class AnalyticsSupport {

  static final BigDecimal HUNDRED = new BigDecimal("100");

  private AnalyticsSupport() {}

  static BigDecimal pct(BigDecimal part, BigDecimal whole) {
    return part.multiply(HUNDRED).divide(whole, 2, RoundingMode.HALF_UP);
  }

  static boolean isFixedCategory(ExpenseCategory category) {
    return category == ExpenseCategory.HOUSING
        || category == ExpenseCategory.UTILITIES
        || category == ExpenseCategory.TELECOM
        || category == ExpenseCategory.SUBSCRIPTIONS;
  }

  static String safeLower(String s) {
    return s != null ? s.trim().toLowerCase(Locale.ROOT) : "";
  }
}
