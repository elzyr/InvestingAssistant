package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import pl.investassist.instrument.entity.Instrument;
import pl.investassist.portfolio.entity.Transaction;

public record MarketRequirements(
    Set<UUID> fxInstrumentIds,
    Set<UUID> soldInstrumentIds,
    Set<String> equityQuoteKeys,
    boolean hasBonds,
    LocalDate earliestLotDate,
    LocalDate earliestForeignBondDate) {

  private static final int FX_MARGIN_DAYS = 10;
  private static final int RECENT_SALE_DAYS = 10;

  /** Current valuation: instruments still held or just sold, and bonds needing history. */
  public static MarketRequirements forOpenPositions(
      List<Transaction> transactions,
      Map<UUID, Instrument> instruments,
      String baseCurrency,
      LocalDate today) {
    Set<UUID> bondInstrumentIds = bondInstrumentIds(transactions, instruments);
    Set<UUID> equityCandidateIds = new LinkedHashSet<>();
    Set<UUID> fxInstrumentIds = new LinkedHashSet<>();
    Set<UUID> soldInstrumentIds = new LinkedHashSet<>();
    LocalDate earliestLotDate = today;

    Ledger ledger = Ledger.replayAll(instruments, transactions);
    for (Map.Entry<Ledger.PositionKey, Position> entry : ledger.positions().entrySet()) {
      Position position = entry.getValue();
      UUID instrumentId = entry.getKey().instrumentId();
      boolean isBond = bondInstrumentIds.contains(instrumentId)
          || BondFamily.isBondPosition(
              instruments.get(instrumentId), entry.getKey().seriesName(), position.hasBondMetadata());
      if (isBond) {
        bondInstrumentIds.add(instrumentId);
      }
      if (position.currentQuantity().compareTo(BigDecimal.ZERO) <= 0) {
        if (isBond) {
          fxInstrumentIds.add(instrumentId);
          earliestLotDate = earliest(earliestLotDate, position.allLots());
        } else if (soldSince(position, today.minusDays(RECENT_SALE_DAYS))) {
          equityCandidateIds.add(instrumentId);
          soldInstrumentIds.add(instrumentId);
        }
        continue;
      }
      equityCandidateIds.add(instrumentId);
      fxInstrumentIds.add(instrumentId);
      earliestLotDate = earliest(earliestLotDate, position.activeLots());
    }
    soldInstrumentIds.removeAll(fxInstrumentIds);
    return build(
        transactions, instruments, baseCurrency, bondInstrumentIds,
        equityCandidateIds, fxInstrumentIds, soldInstrumentIds, earliestLotDate);
  }

  /** Timeline and annual report: every known instrument, since past dates may hold closed positions. */
  public static MarketRequirements forFullHistory(
      List<Transaction> transactions,
      Map<UUID, Instrument> instruments,
      String baseCurrency,
      LocalDate today) {
    return build(
        transactions, instruments, baseCurrency, bondInstrumentIds(transactions, instruments),
        new LinkedHashSet<>(instruments.keySet()), new LinkedHashSet<>(instruments.keySet()), Set.of(), today);
  }

  private static MarketRequirements build(
      List<Transaction> transactions,
      Map<UUID, Instrument> instruments,
      String baseCurrency,
      Set<UUID> bondInstrumentIds,
      Set<UUID> equityCandidateIds,
      Set<UUID> fxInstrumentIds,
      Set<UUID> soldInstrumentIds,
      LocalDate earliestLotDate) {
    return new MarketRequirements(
        fxInstrumentIds,
        soldInstrumentIds,
        equityQuoteKeys(equityCandidateIds, bondInstrumentIds, instruments),
        !bondInstrumentIds.isEmpty(),
        earliestLotDate,
        earliestForeignBondDate(transactions, instruments, baseCurrency));
  }

  /** Pads a history start so FX rates exist for dates just before it. */
  public static LocalDate withFxMargin(LocalDate date) {
    return date.minusDays(FX_MARGIN_DAYS);
  }

  /** Start of FX history: requested start, or 10 days before the earliest lot / foreign bond purchase. */
  public LocalDate fxHistoryStart(LocalDate requestedHistoryStart) {
    LocalDate start = requestedHistoryStart != null
        ? requestedHistoryStart
        : withFxMargin(earliestLotDate);
    if (earliestForeignBondDate != null) {
      LocalDate bondStart = withFxMargin(earliestForeignBondDate);
      if (bondStart.isBefore(start)) {
        start = bondStart;
      }
    }
    return start;
  }

  private static Set<UUID> bondInstrumentIds(
      List<Transaction> transactions, Map<UUID, Instrument> instruments) {
    Set<UUID> bondInstrumentIds = new HashSet<>();
    for (Transaction transaction : transactions) {
      UUID instrumentId = transaction.getInstrumentId();
      Instrument instrument = instrumentId != null ? instruments.get(instrumentId) : null;
      if (instrumentId != null && BondFamily.isBondTransaction(transaction, instrument)) {
        bondInstrumentIds.add(instrumentId);
      }
    }
    for (Map.Entry<UUID, Instrument> entry : instruments.entrySet()) {
      if (BondFamily.isBondPosition(entry.getValue(), null, false)) {
        bondInstrumentIds.add(entry.getKey());
      }
    }
    return bondInstrumentIds;
  }

  private static Set<String> equityQuoteKeys(
      Set<UUID> equityCandidateIds, Set<UUID> bondInstrumentIds, Map<UUID, Instrument> instruments) {
    Set<String> quoteKeys = new LinkedHashSet<>();
    for (UUID instrumentId : equityCandidateIds) {
      Instrument instrument = instruments.get(instrumentId);
      if (instrument != null
          && !bondInstrumentIds.contains(instrumentId)
          && instrument.getSymbol() != null
          && !instrument.getSymbol().isBlank()) {
        quoteKeys.add(MarketSnapshot.quoteKey(instrument, instrumentId));
      }
    }
    return quoteKeys;
  }

  private static LocalDate earliestForeignBondDate(
      List<Transaction> transactions, Map<UUID, Instrument> instruments, String baseCurrency) {
    LocalDate earliest = null;
    for (Transaction transaction : transactions) {
      Instrument instrument =
          transaction.getInstrumentId() != null ? instruments.get(transaction.getInstrumentId()) : null;
      if (transaction.getExecutedAt() != null
          && instrument != null
          && instrument.getCurrency() != null
          && !instrument.getCurrency().name().equals(baseCurrency)
          && BondFamily.isBondTransaction(transaction, instrument)) {
        LocalDate date = transaction.getExecutedAt().toLocalDate();
        if (earliest == null || date.isBefore(earliest)) {
          earliest = date;
        }
      }
    }
    return earliest;
  }

  private static boolean soldSince(Position position, LocalDate date) {
    return position.disposals().stream()
        .anyMatch(disposal ->
            disposal.executedAt() != null && disposal.executedAt().toLocalDate().isAfter(date));
  }

  private static LocalDate earliest(LocalDate current, List<Position.Lot> lots) {
    LocalDate earliest = current;
    if (lots != null) {
      for (Position.Lot lot : lots) {
        if (lot.executedAt() != null && lot.executedAt().toLocalDate().isBefore(earliest)) {
          earliest = lot.executedAt().toLocalDate();
        }
      }
    }
    return earliest;
  }
}
