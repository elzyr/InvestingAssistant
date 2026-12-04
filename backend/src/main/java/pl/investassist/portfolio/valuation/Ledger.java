package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import pl.investassist.instrument.entity.Instrument;
import pl.investassist.portfolio.entity.Transaction;
import pl.investassist.portfolio.enums.TransactionType;

/** Replays transactions in order and keeps positions, dividends and cash flows up to a date. */
final class Ledger {

  record PositionKey(UUID instrumentId, String seriesName) {}

  record DividendKey(UUID instrumentId, String bondFamily) {}

  record Dividends(
      BigDecimal amount, BigDecimal tax, List<CashFlow> flows, List<CashFlow> taxFlows) {

    static final Dividends NONE =
        new Dividends(BigDecimal.ZERO, BigDecimal.ZERO, List.of(), List.of());

    Dividends plus(Dividends other) {
      return new Dividends(
          amount.add(other.amount),
          tax.add(other.tax),
          concat(flows, other.flows),
          concat(taxFlows, other.taxFlows));
    }

    Dividends scaled(BigDecimal amountPart, BigDecimal taxPart, double flowShare) {
      return new Dividends(amountPart, taxPart, scale(flows, flowShare), scale(taxFlows, flowShare));
    }

    private static List<CashFlow> scale(List<CashFlow> flows, double ratio) {
      return flows.stream().map(flow -> new CashFlow(flow.amount() * ratio, flow.date())).toList();
    }
  }

  static <T> List<T> concat(List<T> first, List<T> second) {
    if (second.isEmpty()) {
      return first;
    }
    List<T> combined = new ArrayList<>(first.size() + second.size());
    combined.addAll(first);
    combined.addAll(second);
    return combined;
  }

  private final Map<UUID, Instrument> instruments;
  private final List<Transaction> sortedTransactions;
  private final Map<PositionKey, Position> positions = new LinkedHashMap<>();
  private final Map<DividendKey, Dividends> dividends = new LinkedHashMap<>();
  private final Map<UUID, Transaction> firstTransactionByInstrument = new LinkedHashMap<>();
  private final List<CashFlow> dividendFlows = new ArrayList<>();
  private final List<TaxPolicy.InterestPayout> interestPayouts = new ArrayList<>();
  private int nextTransaction;
  private BigDecimal totalDividends = BigDecimal.ZERO;
  private BigDecimal cumulativeExternalCashFlow = BigDecimal.ZERO;

  Ledger(Map<UUID, Instrument> instruments, List<Transaction> transactions) {
    this.instruments = instruments;
    this.sortedTransactions = transactions.stream().sorted(TransactionAmounts.TX_ORDER).toList();
  }

  static Ledger replayAll(Map<UUID, Instrument> instruments, List<Transaction> transactions) {
    Ledger ledger = new Ledger(instruments, transactions);
    while (ledger.nextTransaction < ledger.sortedTransactions.size()) {
      ledger.apply(ledger.sortedTransactions.get(ledger.nextTransaction++));
    }
    return ledger;
  }

  void advanceTo(LocalDate inclusiveDate) {
    while (nextTransaction < sortedTransactions.size()
        && !sortedTransactions.get(nextTransaction).getExecutedAt().toLocalDate().isAfter(inclusiveDate)) {
      apply(sortedTransactions.get(nextTransaction++));
    }
  }

  Map<PositionKey, Position> positions() {
    return positions;
  }

  Map<DividendKey, Dividends> dividends() {
    return dividends;
  }

  BigDecimal totalDividends() {
    return totalDividends;
  }

  BigDecimal cumulativeExternalCashFlow() {
    return cumulativeExternalCashFlow;
  }

  Transaction firstTransactionOf(UUID instrumentId) {
    return firstTransactionByInstrument.get(instrumentId);
  }

  List<InflationHurdle.CostLot> activeCostLots() {
    List<InflationHurdle.CostLot> lots = new ArrayList<>();
    for (Position position : positions.values()) {
      for (Position.Lot lot : position.activeLots()) {
        lots.add(new InflationHurdle.CostLot(lot.remainingCostBase().doubleValue(), lot.executedAt()));
      }
    }
    return lots;
  }

  List<CashFlow> cashFlows() {
    List<CashFlow> flows = new ArrayList<>(dividendFlows);
    for (Position position : positions.values()) {
      flows.addAll(position.cashFlows());
    }
    return flows;
  }

  List<TaxPolicy.Disposal> disposals() {
    List<TaxPolicy.Disposal> all = new ArrayList<>();
    for (Position position : positions.values()) {
      all.addAll(position.disposals());
    }
    return all;
  }

  List<TaxPolicy.InterestPayout> interestPayouts() {
    return interestPayouts;
  }

  private void apply(Transaction transaction) {
    firstTransactionByInstrument.putIfAbsent(transaction.getInstrumentId(), transaction);
    Instrument instrument = instruments.get(transaction.getInstrumentId());
    boolean bond = BondFamily.isBondTransaction(transaction, instrument);
    if (transaction.getTransactionType() == TransactionType.DIVIDEND) {
      applyDividend(transaction, bond);
      return;
    }
    String series = bond ? BondFamily.normalizeSeries(transaction.getSeriesName()) : null;
    PositionKey key = new PositionKey(transaction.getInstrumentId(), series);
    BigDecimal externalFlow =
        positions.computeIfAbsent(key, ignored -> new Position()).apply(transaction, bond);
    cumulativeExternalCashFlow = cumulativeExternalCashFlow.add(externalFlow);
  }

  private void applyDividend(Transaction transaction, boolean bond) {
    BigDecimal dividendBase = TransactionAmounts.proceedsBase(transaction);
    BigDecimal taxBase = TransactionAmounts.dividendTaxBase(transaction);
    BigDecimal dividendTax =
        TaxPolicy.art30aTax(taxBase, transaction.getWithholdingTaxPct());
    DividendKey key = dividendKey(transaction, bond);
    List<CashFlow> flows = List.of(new CashFlow(dividendBase.doubleValue(), transaction.getExecutedAt()));
    List<CashFlow> taxFlows = dividendTax.signum() > 0
        ? List.of(new CashFlow(-dividendTax.doubleValue(), transaction.getExecutedAt()))
        : List.of();
    dividends.merge(key, new Dividends(dividendBase, dividendTax, flows, taxFlows), Dividends::plus);
    totalDividends = totalDividends.add(dividendBase);
    interestPayouts.add(
        new TaxPolicy.InterestPayout(transaction.getExecutedAt(), taxBase, transaction.getWithholdingTaxPct()));
    cumulativeExternalCashFlow = cumulativeExternalCashFlow.subtract(dividendBase);
    dividendFlows.add(new CashFlow(dividendBase.doubleValue(), transaction.getExecutedAt()));
  }

  private static DividendKey dividendKey(Transaction transaction, boolean bond) {
    String series = BondFamily.normalizeSeries(transaction.getSeriesName());
    if (bond && (series != null || BondFamily.hasBondMetadata(transaction))) {
      String family = BondFamily.resolve(series, transaction.getTermMonths())
          .map(BondFamily::name)
          .orElse(null);
      return new DividendKey(transaction.getInstrumentId(), family);
    }
    return new DividendKey(transaction.getInstrumentId(), null);
  }
}
