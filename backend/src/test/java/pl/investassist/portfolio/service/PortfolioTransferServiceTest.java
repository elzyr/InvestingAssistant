package pl.investassist.portfolio.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import pl.investassist.common.enums.Currency;
import pl.investassist.instrument.entity.Instrument;
import pl.investassist.instrument.enums.InstrumentType;
import pl.investassist.instrument.repository.InstrumentRepository;
import pl.investassist.portfolio.dto.PortfolioTransferDto;
import pl.investassist.portfolio.dto.PortfolioTransferDto.InstrumentData;
import pl.investassist.portfolio.dto.PortfolioTransferDto.PortfolioData;
import pl.investassist.portfolio.dto.PortfolioTransferDto.TransactionData;
import pl.investassist.portfolio.dto.response.PortfolioResponse;
import pl.investassist.portfolio.entity.Portfolio;
import pl.investassist.portfolio.entity.Transaction;
import pl.investassist.portfolio.enums.TransactionType;
import pl.investassist.portfolio.exception.InsufficientPositionException;
import pl.investassist.portfolio.repository.PortfolioRepository;
import pl.investassist.portfolio.repository.TransactionRepository;

@ExtendWith(MockitoExtension.class)
class PortfolioTransferServiceTest {

  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC);

  @Mock private PortfolioService portfolioService;
  @Mock private PortfolioRepository portfolioRepository;
  @Mock private TransactionRepository transactionRepository;
  @Mock private InstrumentRepository instrumentRepository;
  @Mock private TransactionService transactionService;

  private PortfolioTransferService transferService;

  @BeforeEach
  void setUp() {
    transferService =
        new PortfolioTransferService(
            portfolioService,
            portfolioRepository,
            transactionRepository,
            instrumentRepository,
            transactionService,
            FIXED_CLOCK);
  }

  @Test
  void exportPortfolio_exportsMetadataSortedInstrumentsAndTransactions() {
    UUID userId = UUID.randomUUID();
    UUID portfolioId = UUID.randomUUID();
    Portfolio portfolio = new Portfolio();
    portfolio.setId(portfolioId);
    portfolio.setUserId(userId);
    portfolio.setName("Główny");
    portfolio.setDescription("XTB");
    portfolio.setBaseCurrency(Currency.PLN);

    Instrument vwce = instrument(UUID.randomUUID(), "VWCE.DE", "FTSE All-World", InstrumentType.ETF, Currency.EUR);
    Instrument aapl = instrument(UUID.randomUUID(), "AAPL", "Apple Inc.", InstrumentType.STOCK, Currency.USD);

    Transaction tx1 = tx(portfolio, vwce.getId(), TransactionType.BUY, "1.5", "150", Currency.EUR, LocalDateTime.of(2026, 1, 10, 10, 0));
    Transaction tx2 = tx(portfolio, aapl.getId(), TransactionType.BUY, "2", "180", Currency.USD, LocalDateTime.of(2026, 2, 10, 10, 0));

    when(portfolioService.validateAndGetPortfolioEntity(userId, portfolioId)).thenReturn(portfolio);
    when(transactionRepository.findAllByPortfolioIdOrderByExecutedAtAsc(portfolioId)).thenReturn(List.of(tx1, tx2));
    when(instrumentRepository.findAllById(any())).thenReturn(List.of(vwce, aapl));

    PortfolioTransferDto dto = transferService.exportPortfolio(userId, portfolioId);

    assertThat(dto.version()).isEqualTo(1);
    assertThat(dto.portfolio().name()).isEqualTo("Główny");
    assertThat(dto.instruments()).extracting(InstrumentData::symbol).containsExactly("AAPL", "VWCE.DE");
    assertThat(dto.transactions()).extracting(TransactionData::instrumentSymbol).containsExactly("VWCE.DE", "AAPL");
  }

  @Test
  void importPortfolio_createsPortfolioUpsertsMissingInstrumentsAndSavesTransactions() {
    UUID userId = UUID.randomUUID();
    Instrument existingVwce =
        instrument(UUID.randomUUID(), "VWCE.DE", "FTSE All-World", InstrumentType.ETF, Currency.EUR);
    Instrument createdBond =
        instrument(UUID.randomUUID(), "PL_BOND", "Polska obligacja", InstrumentType.BOND, Currency.PLN);

    when(instrumentRepository.findBySymbolInIgnoreCase(anyCollection()))
        .thenReturn(List.of(existingVwce))
        .thenReturn(List.of(createdBond));
    when(portfolioRepository.save(any(Portfolio.class)))
        .thenAnswer(
            inv -> {
              Portfolio saved = inv.getArgument(0);
              saved.setId(UUID.randomUUID());
              return saved;
            });

    PortfolioTransferDto payload =
        new PortfolioTransferDto(
            1,
            new PortfolioData("Imported", "Migrated", Currency.PLN),
            List.of(
                new InstrumentData("vwce.de", "FTSE All-World", InstrumentType.ETF, Currency.EUR, null),
                new InstrumentData("PL_BOND", "Polska obligacja", InstrumentType.BOND, Currency.PLN, null)),
            List.of(
                new TransactionData(
                    "vwce.de",
                    TransactionType.BUY,
                    new BigDecimal("1.5"),
                    new BigDecimal("150.00"),
                    BigDecimal.ZERO,
                    Currency.EUR,
                    BigDecimal.ONE,
                    new BigDecimal("950.00"),
                    null,
                    LocalDateTime.of(2026, 3, 1, 10, 0),
                    null,
                    null,
                    null,
                    null,
                    null,
                    new BigDecimal("0.50")),
                new TransactionData(
                    "PL_BOND",
                    TransactionType.BUY,
                    new BigDecimal("20"),
                    new BigDecimal("100.00"),
                    BigDecimal.ZERO,
                    Currency.PLN,
                    BigDecimal.ONE,
                    new BigDecimal("2000.00"),
                    null,
                    LocalDateTime.of(2026, 2, 1, 12, 0),
                    null,
                    new BigDecimal("4.40"),
                    null,
                    36,
                    null,
                    null)));

    PortfolioResponse response = transferService.importPortfolio(userId, payload);

    assertThat(response.id()).isNotNull();
    assertThat(response.name()).isEqualTo("Imported");
    verify(instrumentRepository)
        .upsertIgnore(any(UUID.class), eq("PL_BOND"), eq("Polska obligacja"), eq("BOND"), eq("PLN"), eq(null));

    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<Transaction>> txCaptor = ArgumentCaptor.forClass(List.class);
    verify(transactionRepository).saveAll(txCaptor.capture());
    assertThat(txCaptor.getValue()).hasSize(2);
    assertThat(txCaptor.getValue().get(0).getInstrumentId()).isEqualTo(createdBond.getId());
    assertThat(txCaptor.getValue().get(1).getInstrumentId()).isEqualTo(existingVwce.getId());
  }

  @Test
  void importPortfolio_rejectsOversellWithoutSavingTransactions() {
    UUID userId = UUID.randomUUID();
    Instrument vwce = instrument(UUID.randomUUID(), "VWCE.DE", "FTSE All-World", InstrumentType.ETF, Currency.EUR);
    when(instrumentRepository.findBySymbolInIgnoreCase(anyCollection())).thenReturn(List.of(vwce));
    when(portfolioRepository.save(any(Portfolio.class)))
        .thenAnswer(
            inv -> {
              Portfolio p = inv.getArgument(0);
              p.setId(UUID.randomUUID());
              return p;
            });

    PortfolioTransferDto payload =
        new PortfolioTransferDto(
            1,
            new PortfolioData("Invalid", null, Currency.PLN),
            List.of(),
            List.of(
                new TransactionData(
                    "VWCE.DE",
                    TransactionType.SELL,
                    BigDecimal.ONE,
                    new BigDecimal("100.00"),
                    BigDecimal.ZERO,
                    Currency.EUR,
                    BigDecimal.ONE,
                    new BigDecimal("430.00"),
                    null,
                    LocalDateTime.of(2026, 1, 10, 10, 0),
                    null,
                    null,
                    null,
                    null,
                    null,
                    null)));

    assertThatThrownBy(() -> transferService.importPortfolio(userId, payload))
        .isInstanceOf(InsufficientPositionException.class);
    verify(transactionRepository, never()).saveAll(any());
  }

  @Test
  void importPortfolio_rejectsUnknownInstrumentSymbol() {
    UUID userId = UUID.randomUUID();
    when(instrumentRepository.findBySymbolInIgnoreCase(anyCollection())).thenReturn(List.of());

    PortfolioTransferDto payload =
        new PortfolioTransferDto(
            1,
            new PortfolioData("Missing", null, Currency.PLN),
            List.of(),
            List.of(
                new TransactionData(
                    "UNKNOWN",
                    TransactionType.BUY,
                    BigDecimal.ONE,
                    BigDecimal.TEN,
                    BigDecimal.ZERO,
                    Currency.USD,
                    BigDecimal.ONE,
                    BigDecimal.TEN,
                    null,
                    LocalDateTime.of(2026, 1, 10, 10, 0),
                    null,
                    null,
                    null,
                    null,
                    null,
                    null)));

    assertThatThrownBy(() -> transferService.importPortfolio(userId, payload))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("UNKNOWN");
  }

  private static Instrument instrument(
      UUID id, String symbol, String name, InstrumentType type, Currency currency) {
    Instrument inst = new Instrument();
    inst.setId(id);
    inst.setSymbol(symbol);
    inst.setName(name);
    inst.setType(type);
    inst.setCurrency(currency);
    return inst;
  }

  private static Transaction tx(
      Portfolio portfolio,
      UUID instrumentId,
      TransactionType type,
      String qty,
      String price,
      Currency currency,
      LocalDateTime executedAt) {
    Transaction tx = new Transaction();
    tx.setId(UUID.randomUUID());
    tx.setPortfolio(portfolio);
    tx.setInstrumentId(instrumentId);
    tx.setTransactionType(type);
    tx.setQuantity(new BigDecimal(qty));
    tx.setPrice(new BigDecimal(price));
    tx.setCommission(BigDecimal.ZERO);
    tx.setCurrency(currency);
    tx.setExchangeRate(BigDecimal.ONE);
    tx.setBaseAmount(new BigDecimal(qty).multiply(new BigDecimal(price)));
    tx.setExecutedAt(executedAt);
    return tx;
  }
}
