package pl.investassist.portfolio.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.investassist.common.exception.ResourceNotFoundException;
import pl.investassist.instrument.dto.InstrumentResponse;
import pl.investassist.instrument.entity.Instrument;
import pl.investassist.instrument.repository.InstrumentRepository;
import pl.investassist.portfolio.dto.PortfolioTransferDto;
import pl.investassist.portfolio.dto.PortfolioTransferDto.InstrumentData;
import pl.investassist.portfolio.dto.PortfolioTransferDto.PortfolioData;
import pl.investassist.portfolio.dto.PortfolioTransferDto.TransactionData;
import pl.investassist.portfolio.dto.request.CreateTransactionRequest;
import pl.investassist.portfolio.dto.response.PortfolioResponse;
import pl.investassist.portfolio.entity.Portfolio;
import pl.investassist.portfolio.entity.Transaction;
import pl.investassist.portfolio.repository.PortfolioRepository;
import pl.investassist.portfolio.repository.TransactionRepository;
import pl.investassist.portfolio.valuation.BondFamily;
import pl.investassist.portfolio.valuation.Position;
import pl.investassist.portfolio.valuation.TransactionAmounts;

@Service
public class PortfolioTransferService {

  private final PortfolioService portfolioService;
  private final PortfolioRepository portfolioRepository;
  private final TransactionRepository transactionRepository;
  private final InstrumentRepository instrumentRepository;
  private final TransactionService transactionService;
  private final Clock clock;

  public PortfolioTransferService(
      PortfolioService portfolioService,
      PortfolioRepository portfolioRepository,
      TransactionRepository transactionRepository,
      InstrumentRepository instrumentRepository,
      TransactionService transactionService,
      Clock clock) {
    this.portfolioService = portfolioService;
    this.portfolioRepository = portfolioRepository;
    this.transactionRepository = transactionRepository;
    this.instrumentRepository = instrumentRepository;
    this.transactionService = transactionService;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public PortfolioTransferDto exportPortfolio(UUID userId, UUID portfolioId) {
    Portfolio portfolio = portfolioService.validateAndGetPortfolioEntity(userId, portfolioId);
    List<Transaction> transactions =
        transactionRepository.findAllByPortfolioIdOrderByExecutedAtAsc(portfolioId);

    Set<UUID> instrumentIds = new LinkedHashSet<>();
    for (Transaction tx : transactions) {
      instrumentIds.add(tx.getInstrumentId());
    }

    Map<UUID, Instrument> instrumentsById = new HashMap<>();
    if (!instrumentIds.isEmpty()) {
      for (Instrument inst : instrumentRepository.findAllById(instrumentIds)) {
        instrumentsById.put(inst.getId(), inst);
      }
    }

    List<TransactionData> exportedTxs = new ArrayList<>(transactions.size());
    for (Transaction tx : transactions) {
      Instrument inst = instrumentsById.get(tx.getInstrumentId());
      if (inst == null) {
        throw new ResourceNotFoundException("Instrument not found with UUID: " + tx.getInstrumentId());
      }
      exportedTxs.add(TransactionData.from(tx, inst.getSymbol()));
    }

    List<InstrumentData> exportedInstruments =
        instrumentsById.values().stream()
            .sorted(Comparator.comparing(Instrument::getSymbol, String.CASE_INSENSITIVE_ORDER))
            .map(InstrumentData::from)
            .toList();

    return new PortfolioTransferDto(
        1, PortfolioData.from(portfolio), exportedInstruments, exportedTxs);
  }

  @Transactional
  public PortfolioResponse importPortfolio(UUID userId, PortfolioTransferDto payload) {
    Map<String, Instrument> instrumentsBySymbol = resolveInstruments(payload);

    Portfolio portfolio = new Portfolio();
    portfolio.setUserId(userId);
    portfolio.setName(payload.portfolio().name().trim());
    String description = payload.portfolio().description();
    portfolio.setDescription(description != null && !description.isBlank() ? description.trim() : null);
    portfolio.setBaseCurrency(payload.portfolio().baseCurrency());
    Portfolio savedPortfolio = portfolioRepository.save(portfolio);

    if (payload.transactions().isEmpty()) {
      return PortfolioResponse.from(savedPortfolio);
    }

    List<Transaction> candidateTxs = new ArrayList<>(payload.transactions().size());
    Map<TransactionService.HoldingScope, List<Transaction>> byScope = new LinkedHashMap<>();

    for (TransactionData txData : payload.transactions()) {
      String symbol = normalizeSymbol(txData.instrumentSymbol());
      Instrument instrument = instrumentsBySymbol.get(symbol);
      if (instrument == null) {
        throw new IllegalArgumentException("Unknown instrument symbol: " + txData.instrumentSymbol());
      }
      Transaction entity = buildTransaction(savedPortfolio, instrument, txData);
      candidateTxs.add(entity);
      TransactionService.HoldingScope scope =
          TransactionService.scope(InstrumentResponse.from(instrument), entity);
      byScope.computeIfAbsent(scope, k -> new ArrayList<>()).add(entity);
    }

    for (List<Transaction> scopedTxs : byScope.values()) {
      Position.replayValidated(scopedTxs);
    }

    candidateTxs.sort(TransactionAmounts.TX_ORDER);
    transactionRepository.saveAll(candidateTxs);
    return PortfolioResponse.from(savedPortfolio);
  }

  private Map<String, Instrument> resolveInstruments(PortfolioTransferDto payload) {
    Map<String, InstrumentData> declared = new LinkedHashMap<>();
    if (payload.instruments() != null) {
      for (InstrumentData inst : payload.instruments()) {
        declared.putIfAbsent(normalizeSymbol(inst.symbol()), inst);
      }
    }

    Set<String> requiredSymbols = new LinkedHashSet<>(declared.keySet());
    for (TransactionData tx : payload.transactions()) {
      requiredSymbols.add(normalizeSymbol(tx.instrumentSymbol()));
    }
    if (requiredSymbols.isEmpty()) {
      return Map.of();
    }

    Map<String, Instrument> bySymbol = new HashMap<>();
    for (Instrument existing : instrumentRepository.findBySymbolInIgnoreCase(requiredSymbols)) {
      bySymbol.put(normalizeSymbol(existing.getSymbol()), existing);
    }

    List<String> createdSymbols = new ArrayList<>();
    for (String symbol : requiredSymbols) {
      if (bySymbol.containsKey(symbol)) {
        continue;
      }
      InstrumentData spec = declared.get(symbol);
      if (spec == null) {
        throw new IllegalArgumentException("Unknown instrument symbol: " + symbol);
      }
      String category = spec.assetCategory() != null ? spec.assetCategory().name() : null;
      instrumentRepository.upsertIgnore(
          UUID.randomUUID(),
          symbol,
          spec.name().trim(),
          spec.type().name(),
          spec.currency().name(),
          category);
      createdSymbols.add(symbol);
    }

    if (!createdSymbols.isEmpty()) {
      for (Instrument created : instrumentRepository.findBySymbolInIgnoreCase(createdSymbols)) {
        bySymbol.put(normalizeSymbol(created.getSymbol()), created);
      }
    }
    return bySymbol;
  }

  private Transaction buildTransaction(
      Portfolio portfolio, Instrument instrument, TransactionData txData) {
    CreateTransactionRequest request = toCreateRequest(instrument.getId(), txData);
    TransactionService.validateCommissionNotExceedingGross(request);

    String series = BondFamily.normalizeSeries(txData.seriesName());
    validateBondForImport(instrument, series, txData);

    LocalDateTime executedAt =
        txData.executedAt() != null ? txData.executedAt() : LocalDateTime.now(clock);
    TransactionService.Financials financials =
        txData.baseAmount() != null && txData.exchangeRate() != null
            ? new TransactionService.Financials(
                txData.exchangeRate(), txData.baseAmount(), txData.exchangeRateToBase())
            : transactionService.resolveFinancials(
                InstrumentResponse.from(instrument), portfolio, request, executedAt.toLocalDate());

    Transaction transaction =
        TransactionService.copyRequestInto(new Transaction(), portfolio, request, financials, series);
    transaction.setExecutedAt(executedAt);
    return transaction;
  }

  private static void validateBondForImport(
      Instrument instrument, String series, TransactionData txData) {
    boolean hasMetadata =
        txData.bondRate() != null || txData.bondMargin() != null || txData.termMonths() != null;
    if (!BondFamily.isBond(instrument.getType(), instrument.getSymbol(), series, hasMetadata)) {
      return;
    }
    Optional<BondFamily> family = BondFamily.resolve(series, txData.termMonths());
    if (family.isEmpty()) {
      throw new IllegalArgumentException(
          "Unsupported or unknown treasury bond series: " + txData.seriesName());
    }
    if (txData.termMonths() != null && !txData.termMonths().equals(family.get().termMonths())) {
      throw new IllegalArgumentException(
          "Bond series "
              + family.get().name()
              + " requires termMonths="
              + family.get().termMonths()
              + ", got "
              + txData.termMonths());
    }
  }

  private static CreateTransactionRequest toCreateRequest(
      UUID instrumentId, TransactionData txData) {
    return new CreateTransactionRequest(
        instrumentId,
        txData.transactionType(),
        txData.price(),
        txData.quantity(),
        txData.commission(),
        txData.currency(),
        txData.executedAt(),
        txData.seriesName(),
        txData.bondRate(),
        txData.bondMargin(),
        txData.termMonths(),
        txData.baseAmount(),
        txData.exchangeRateToBase(),
        txData.withholdingTaxPct(),
        txData.fxFeePct());
  }

  private static String normalizeSymbol(String symbol) {
    return symbol.trim().toUpperCase(Locale.ROOT);
  }
}
