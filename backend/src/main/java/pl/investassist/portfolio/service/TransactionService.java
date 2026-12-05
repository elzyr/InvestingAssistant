package pl.investassist.portfolio.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import pl.investassist.common.enums.Currency;
import pl.investassist.common.exception.ResourceNotFoundException;
import pl.investassist.instrument.dto.InstrumentResponse;
import pl.investassist.instrument.service.InstrumentService;
import pl.investassist.marketdata.port.CurrencyDataPort;
import pl.investassist.portfolio.dto.request.CreateTransactionRequest;
import pl.investassist.portfolio.dto.response.TransactionResponse;
import pl.investassist.portfolio.entity.Portfolio;
import pl.investassist.portfolio.entity.Transaction;
import pl.investassist.portfolio.enums.TransactionType;
import pl.investassist.portfolio.repository.PortfolioRepository;
import pl.investassist.portfolio.repository.TransactionRepository;
import pl.investassist.portfolio.valuation.BondFamily;
import pl.investassist.portfolio.valuation.Position;
import pl.investassist.portfolio.valuation.TransactionAmounts;

@Service
public class TransactionService {

  private record HoldingScope(UUID instrumentId, boolean bond, String series) {}

  private record Financials(
      BigDecimal exchangeRate, BigDecimal baseAmount, BigDecimal exchangeRateToBase) {}

  private final TransactionRepository transactionRepository;
  private final PortfolioRepository portfolioRepository;
  private final PortfolioService portfolioService;
  private final CurrencyDataPort currencyDataPort;
  private final InstrumentService instrumentService;
  private final PortfolioCacheService portfolioCacheService;
  private final TransactionTemplate transactionTemplate;
  private final Clock clock;

  TransactionService(
      TransactionRepository transactionRepository,
      PortfolioRepository portfolioRepository,
      PortfolioService portfolioService,
      CurrencyDataPort currencyDataPort,
      InstrumentService instrumentService,
      PortfolioCacheService portfolioCacheService,
      PlatformTransactionManager transactionManager,
      Clock clock) {
    this.transactionRepository = transactionRepository;
    this.portfolioRepository = portfolioRepository;
    this.portfolioService = portfolioService;
    this.currencyDataPort = currencyDataPort;
    this.instrumentService = instrumentService;
    this.portfolioCacheService = portfolioCacheService;
    this.transactionTemplate = new TransactionTemplate(transactionManager);
    this.clock = clock;
  }

  public TransactionResponse createTransaction(
      UUID userId, UUID portfolioId, CreateTransactionRequest request) {
    InstrumentResponse instrument = instrumentService.getInstrument(request.instrumentId());
    Portfolio portfolio = portfolioService.validateAndGetPortfolioEntity(userId, portfolioId);
    validateCommissionNotExceedingGross(request);

    LocalDateTime executedAt =
        request.executedAt() != null ? request.executedAt() : LocalDateTime.now(clock);
    Financials financials =
        resolveFinancials(instrument, portfolio, request, executedAt.toLocalDate());
    String series = BondFamily.normalizeSeries(request.seriesName());
    validateBondRequest(instrument, series, request);

    return executePortfolioWrite(portfolioId, lockedPortfolio -> {
      Transaction transaction =
          copyRequestInto(new Transaction(), lockedPortfolio, request, financials, series);
      transaction.setExecutedAt(executedAt);
      if (request.transactionType() == TransactionType.SELL) {
        validateNewSell(portfolioId, instrument, transaction);
      }
      return TransactionResponse.from(transactionRepository.save(transaction));
    });
  }

  public TransactionResponse updateTransaction(
      UUID userId, UUID portfolioId, UUID transactionId, CreateTransactionRequest request) {
    Portfolio portfolio = portfolioService.validateAndGetPortfolioEntity(userId, portfolioId);
    InstrumentResponse instrument = instrumentService.getInstrument(request.instrumentId());
    validateCommissionNotExceedingGross(request);

    LocalDate transactionDate = request.executedAt() != null
        ? request.executedAt().toLocalDate()
        : findTransaction(portfolioId, transactionId).getExecutedAt().toLocalDate();
    Financials financials =
        resolveFinancials(instrument, portfolio, request, transactionDate);
    String series = BondFamily.normalizeSeries(request.seriesName());
    validateBondRequest(instrument, series, request);

    return executePortfolioWrite(portfolioId, lockedPortfolio -> {
      Transaction transaction = findTransaction(portfolioId, transactionId);
      if (request.executedAt() == null
          && !transaction.getExecutedAt().toLocalDate().equals(transactionDate)) {
        throw new OptimisticLockingFailureException("Transaction timestamp was modified concurrently");
      }
      LocalDateTime executedAt =
          request.executedAt() != null ? request.executedAt() : transaction.getExecutedAt();

      Transaction candidate =
          copyRequestInto(new Transaction(), lockedPortfolio, request, financials, series);
      candidate.setId(transaction.getId());
      candidate.setExecutedAt(executedAt);
      validateUpdate(portfolioId, transaction, candidate, instrument, request);

      copyRequestInto(transaction, lockedPortfolio, request, financials, series);
      transaction.setExecutedAt(executedAt);
      return TransactionResponse.from(transactionRepository.save(transaction));
    });
  }

  public void deleteTransaction(UUID userId, UUID portfolioId, UUID transactionId) {
    executePortfolioWrite(portfolioId, lockedPortfolio -> {
      PortfolioService.requireOwner(lockedPortfolio, userId);
      Transaction transaction = findTransaction(portfolioId, transactionId);
      validateDelete(portfolioId, transaction);
      transactionRepository.delete(transaction);
      return null;
    });
  }

  @Transactional(readOnly = true)
  public List<TransactionResponse> getTransactions(UUID userId, UUID portfolioId) {
    portfolioService.validateAndGetPortfolioEntity(userId, portfolioId);
    return transactionRepository.findAllByPortfolioIdOrderByExecutedAtDesc(portfolioId).stream()
        .map(TransactionResponse::from)
        .toList();
  }

  private Transaction findTransaction(UUID portfolioId, UUID transactionId) {
    return transactionRepository.findByIdAndPortfolioId(transactionId, portfolioId)
        .orElseThrow(() -> new ResourceNotFoundException("Transaction not found with id: " + transactionId));
  }

  private static void validateBondRequest(
      InstrumentResponse instrument, String series, CreateTransactionRequest request) {
    boolean hasMetadata =
        request.bondRate() != null || request.bondMargin() != null || request.termMonths() != null;
    if (!BondFamily.isBond(instrument.type(), instrument.symbol(), series, hasMetadata)) {
      return;
    }
    BondFamily family = BondFamily.find(series)
        .orElseThrow(() -> new IllegalArgumentException(
            "Unsupported or unknown treasury bond series: " + request.seriesName()));
    if (request.termMonths() != null && request.termMonths() != family.termMonths()) {
      throw new IllegalArgumentException(
          "Bond series " + family.name() + " requires termMonths=" + family.termMonths()
              + ", got " + request.termMonths());
    }
  }

  private static Transaction copyRequestInto(
      Transaction target,
      Portfolio portfolio,
      CreateTransactionRequest request,
      Financials financials,
      String series) {
    target.setPortfolio(portfolio);
    target.setInstrumentId(request.instrumentId());
    target.setTransactionType(request.transactionType());
    target.setQuantity(request.quantity());
    target.setPrice(request.price());
    target.setCommission(request.commission());
    target.setCurrency(request.currency());
    target.setExchangeRate(financials.exchangeRate());
    target.setBaseAmount(financials.baseAmount());
    target.setExchangeRateToBase(financials.exchangeRateToBase());
    target.setSeriesName(series);
    target.setBondRate(request.bondRate());
    target.setBondMargin(request.bondMargin());
    target.setTermMonths(request.termMonths());
    target.setWithholdingTaxPct(request.withholdingTaxPct());
    target.setFxFeePct(request.fxFeePct());
    return target;
  }

  private static void validateCommissionNotExceedingGross(CreateTransactionRequest request) {
    if (request.transactionType() == TransactionType.SELL
        || request.transactionType() == TransactionType.DIVIDEND) {
      BigDecimal gross = request.price().multiply(request.quantity());
      if (request.commission().compareTo(gross) > 0) {
        throw new IllegalArgumentException(
            "Commission cannot exceed gross amount on " + request.transactionType());
      }
    }
  }

  private void validateNewSell(
      UUID portfolioId, InstrumentResponse instrument, Transaction candidate) {
    replay(portfolioId, scope(instrument, candidate), null, List.of(candidate));
  }

  private void validateDelete(UUID portfolioId, Transaction transaction) {
    if (transaction.getTransactionType() != TransactionType.BUY) {
      return;
    }
    InstrumentResponse instrument = instrumentService.getInstrument(transaction.getInstrumentId());
    replay(portfolioId, scope(instrument, transaction), transaction.getId(), List.of());
  }

  private void validateUpdate(
      UUID portfolioId,
      Transaction existing,
      Transaction candidate,
      InstrumentResponse instrument,
      CreateTransactionRequest request) {
    UUID oldInstrumentId = existing.getInstrumentId();
    boolean samePosition = isSamePosition(existing, candidate, instrument);

    if (!samePosition && existing.getTransactionType() == TransactionType.BUY) {
      InstrumentResponse oldInstrument = oldInstrumentId.equals(request.instrumentId())
          ? instrument
          : instrumentService.getInstrument(oldInstrumentId);
      replay(portfolioId, scope(oldInstrument, existing), existing.getId(), List.of());
    }
    if (request.transactionType() == TransactionType.SELL
        || (samePosition && existing.getTransactionType() == TransactionType.BUY)) {
      replay(portfolioId, scope(instrument, candidate), existing.getId(), List.of(candidate));
    }
  }

  private static boolean isSamePosition(
      Transaction existing, Transaction candidate, InstrumentResponse instrument) {
    if (!existing.getInstrumentId().equals(candidate.getInstrumentId())) {
      return false;
    }
    HoldingScope existingScope = scope(instrument, existing);
    HoldingScope candidateScope = scope(instrument, candidate);
    return Objects.equals(
        existingScope.bond() ? existingScope.series() : null,
        candidateScope.bond() ? candidateScope.series() : null);
  }

  private static HoldingScope scope(InstrumentResponse instrument, Transaction transaction) {
    String series = BondFamily.normalizeSeries(transaction.getSeriesName());
    boolean bond = BondFamily.isBond(
        instrument.type(), instrument.symbol(), series, BondFamily.hasBondMetadata(transaction));
    return new HoldingScope(transaction.getInstrumentId(), bond, series);
  }

  private void replay(
      UUID portfolioId, HoldingScope scope, UUID excludedTransactionId, List<Transaction> additions) {
    List<Transaction> simulated = new ArrayList<>();
    List<Transaction> existingTransactions = transactionRepository
        .findAllByPortfolioIdAndInstrumentIdOrderByExecutedAtAsc(portfolioId, scope.instrumentId());
    for (Transaction existing : existingTransactions) {
      boolean excluded =
          excludedTransactionId != null && excludedTransactionId.equals(existing.getId());
      boolean sameSeries = !scope.bond()
          || Objects.equals(BondFamily.normalizeSeries(existing.getSeriesName()), scope.series());
      if (!excluded && sameSeries) {
        simulated.add(existing);
      }
    }
    simulated.addAll(additions);
    Position.replayValidated(simulated);
  }

  private Financials resolveFinancials(
      InstrumentResponse instrument,
      Portfolio portfolio,
      CreateTransactionRequest request,
      LocalDate transactionDate) {
    Currency baseCurrency = portfolio.getBaseCurrency();
    Currency currency = request.currency();
    BigDecimal customRateToBase = request.exchangeRateToBase();
    boolean crossCurrencyBuy = request.transactionType() == TransactionType.BUY
        && instrument.currency() != null
        && !instrument.currency().equals(currency);
    boolean customInstrumentToBase = crossCurrencyBuy
        && customRateToBase != null
        && currency != null
        && currency.equals(baseCurrency);

    BigDecimal exchangeRate = BigDecimal.ONE;
    if (crossCurrencyBuy) {
      exchangeRate = customInstrumentToBase
          ? customRateToBase
          : currencyDataPort.getExchangeRate(instrument.currency(), currency, transactionDate);
    }
    boolean sameAsBaseCurrency = currency != null && currency.equals(baseCurrency);
    BigDecimal exchangeRateToBase =
        (customInstrumentToBase || sameAsBaseCurrency) ? BigDecimal.ONE : customRateToBase;
    if (exchangeRateToBase == null) {
      exchangeRateToBase = currencyDataPort.getNbpTaxRate(currency, baseCurrency, transactionDate);
    }
    exchangeRate = limitScale(exchangeRate);
    exchangeRateToBase = limitScale(exchangeRateToBase);

    BigDecimal baseAmount = request.baseAmount();
    if (baseAmount == null) {
      BigDecimal netTotal = TransactionAmounts.netTotal(
          request.transactionType(), request.price(), request.quantity(), request.commission());
      boolean sameUnitRate =
          currency.equals(baseCurrency) && exchangeRateToBase.compareTo(BigDecimal.ONE) == 0;
      BigDecimal baseBeforeFee = sameUnitRate ? netTotal : netTotal.multiply(exchangeRateToBase);
      baseAmount =
          applyFxFee(request.transactionType(), baseBeforeFee, request.fxFeePct(), sameUnitRate);
    }
    return new Financials(exchangeRate, baseAmount, exchangeRateToBase);
  }

  private static BigDecimal limitScale(BigDecimal rate) {
    return rate.scale() > 8 ? rate.setScale(8, RoundingMode.HALF_UP) : rate;
  }

  private static BigDecimal applyFxFee(
      TransactionType transactionType,
      BigDecimal baseBeforeFee,
      BigDecimal fxFeePct,
      boolean sameUnitRate) {
    if (fxFeePct != null && fxFeePct.signum() > 0) {
      BigDecimal feeFraction = fxFeePct.divide(new BigDecimal("100"), 8, RoundingMode.HALF_UP);
      BigDecimal multiplier = transactionType == TransactionType.BUY
          ? BigDecimal.ONE.add(feeFraction)
          : BigDecimal.ONE.subtract(feeFraction).max(BigDecimal.ZERO);
      return baseBeforeFee.multiply(multiplier).setScale(4, RoundingMode.HALF_UP);
    }
    return sameUnitRate ? baseBeforeFee : baseBeforeFee.setScale(4, RoundingMode.HALF_UP);
  }

  private <T> T executePortfolioWrite(UUID portfolioId, Function<Portfolio, T> work) {
    return transactionTemplate.execute(status -> {
      Portfolio lockedPortfolio = portfolioRepository.findByIdWithLock(portfolioId)
          .orElseThrow(() -> new ResourceNotFoundException("Portfolio not found: " + portfolioId));
      T result = work.apply(lockedPortfolio);
      portfolioCacheService.evictPortfolioAfterCommit(portfolioId);
      return result;
    });
  }
}
