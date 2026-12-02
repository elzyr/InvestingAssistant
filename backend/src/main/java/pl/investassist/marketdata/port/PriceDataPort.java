package pl.investassist.marketdata.port;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import pl.investassist.marketdata.dto.MarketQuoteResponse;
import pl.investassist.marketdata.model.ExternalInstrument;
import pl.investassist.marketdata.model.MarketQuote;
import pl.investassist.marketdata.model.PriceHistory;

public interface PriceDataPort {

  List<ExternalInstrument> searchInstruments(String query);

  MarketQuoteResponse getQuote(String symbol);

  Map<String, MarketQuote> getBatchQuotes(Collection<String> symbols);

  Map<String, PriceHistory> getBatchHistory(Collection<String> symbols, LocalDate startDate);
}
