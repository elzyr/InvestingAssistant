package pl.investassist.instrument.enums;

import pl.investassist.common.enums.Currency;
import java.util.Locale;

public enum AssetCategory {
  TREASURY_BONDS,
  SP500,
  ETF_ALL_WORLD,
  ETF_WORLD,
  EMERGING_MARKETS,
  PL_STOCKS,
  US_STOCKS,
  OTHER;

  // Best-effort category for discovered instruments; null keeps it uncategorized
  public static AssetCategory guess(
      String symbol, String name, InstrumentType type, Currency currency) {
    String text = name != null ? name.toLowerCase(Locale.ROOT) : "";
    if (type == InstrumentType.ETF) {
      if (text.contains("emerging")) {
        return EMERGING_MARKETS;
      }
      if (text.contains("all-world") || text.contains("all world") || text.contains("acwi")) {
        return ETF_ALL_WORLD;
      }
      if (text.contains("msci world")) {
        return ETF_WORLD;
      }
      return text.contains("s&p 500") ? SP500 : null;
    }
    if (type == InstrumentType.STOCK && symbol != null) {
      if (currency == Currency.PLN && symbol.endsWith(".WA")) {
        return PL_STOCKS;
      }
      if (currency == Currency.USD && symbol.indexOf('.') < 0) {
        return US_STOCKS;
      }
    }
    return null;
  }
}
