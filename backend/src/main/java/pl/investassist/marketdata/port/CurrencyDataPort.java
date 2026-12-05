package pl.investassist.marketdata.port;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import java.util.NavigableMap;
import pl.investassist.common.enums.Currency;
import pl.investassist.marketdata.model.CurrencyPair;
import pl.investassist.marketdata.model.FxSeries;

public interface CurrencyDataPort {

  BigDecimal getExchangeRate(Currency from, Currency to, LocalDate date);

  BigDecimal getNbpTaxRate(Currency from, Currency to, LocalDate eventDate);

  Map<String, FxSeries> getBatchFxHistory(
      Collection<CurrencyPair> pairs, LocalDate startDate, LocalDate endDate);

  NavigableMap<LocalDate, BigDecimal> getNbpReferenceRates();
}
