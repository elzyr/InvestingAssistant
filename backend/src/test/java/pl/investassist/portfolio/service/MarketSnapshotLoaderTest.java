package pl.investassist.portfolio.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pl.investassist.common.enums.Currency;
import pl.investassist.instrument.entity.Instrument;
import pl.investassist.marketdata.exception.MarketDataUnavailableException;
import pl.investassist.marketdata.port.CurrencyDataPort;
import pl.investassist.marketdata.port.MarketAnalyticsPort;
import pl.investassist.marketdata.port.PriceDataPort;
import pl.investassist.portfolio.entity.Portfolio;
import pl.investassist.portfolio.entity.Transaction;
import pl.investassist.portfolio.enums.TransactionType;

class MarketSnapshotLoaderTest {

  private static final LocalDateTime NOW = LocalDateTime.of(2026, 6, 15, 12, 0);

  private final CurrencyDataPort currencyDataPort = mock(CurrencyDataPort.class);
  private final MarketSnapshotLoader loader = new MarketSnapshotLoader(
      mock(PriceDataPort.class), currencyDataPort, mock(MarketAnalyticsPort.class));

  @Test
  void missingFxForRecentlySoldPositionDoesNotFailValuation() {
    when(currencyDataPort.getBatchFxHistory(any(), any(), any()))
        .thenThrow(new MarketDataUnavailableException("down"));

    assertThatCode(() -> load(TransactionType.BUY, TransactionType.SELL)).doesNotThrowAnyException();
  }

  @Test
  void missingFxForOpenPositionStillFailsValuation() {
    when(currencyDataPort.getBatchFxHistory(any(), any(), any()))
        .thenThrow(new MarketDataUnavailableException("down"));

    assertThatThrownBy(() -> load(TransactionType.BUY))
        .isInstanceOf(MarketDataUnavailableException.class);
  }

  private void load(TransactionType... types) {
    Portfolio portfolio = new Portfolio();
    portfolio.setId(UUID.randomUUID());
    portfolio.setBaseCurrency(Currency.PLN);
    Instrument instrument = new Instrument();
    instrument.setId(UUID.randomUUID());
    instrument.setSymbol("VOO");
    instrument.setCurrency(Currency.USD);

    List<Transaction> transactions = java.util.Arrays.stream(types)
        .map(type -> {
          Transaction transaction = new Transaction();
          transaction.setId(UUID.randomUUID());
          transaction.setPortfolio(portfolio);
          transaction.setInstrumentId(instrument.getId());
          transaction.setTransactionType(type);
          transaction.setQuantity(BigDecimal.ONE);
          transaction.setPrice(new BigDecimal("400"));
          transaction.setCommission(BigDecimal.ZERO);
          transaction.setCurrency(Currency.PLN);
          transaction.setExchangeRate(new BigDecimal("4"));
          transaction.setExchangeRateToBase(BigDecimal.ONE);
          transaction.setBaseAmount(new BigDecimal("400"));
          transaction.setExecutedAt(NOW.minusDays(type == TransactionType.BUY ? 30 : 1));
          return transaction;
        })
        .toList();

    loader.load(
        portfolio,
        transactions,
        Map.of(instrument.getId(), instrument),
        new MarketSnapshotLoader.Scope.Valuation(),
        NOW);
  }
}
