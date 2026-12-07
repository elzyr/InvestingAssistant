package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import pl.investassist.common.enums.Currency;
import pl.investassist.portfolio.entity.Transaction;
import pl.investassist.portfolio.enums.TransactionType;
import pl.investassist.portfolio.exception.InsufficientPositionException;

public final class Position {

  private final List<Lot> lots = new ArrayList<>();
  private final List<CashFlow> cashFlows = new ArrayList<>();
  private final List<TaxPolicy.Disposal> disposals = new ArrayList<>();
  private BigDecimal currentQuantity = BigDecimal.ZERO;
  private BigDecimal realizedProfitBase = BigDecimal.ZERO;
  private boolean bondMetadata;
  private Integer lastTermMonths;

  /** Replays in order and fails on the first sell that exceeds the quantity held. */
  public static Position replayValidated(List<Transaction> transactions) {
    Position position = new Position();
    transactions.stream()
        .sorted(TransactionAmounts.TX_ORDER)
        .forEach(transaction -> {
          position.requireSufficientQuantity(transaction);
          position.apply(transaction, false);
        });
    return position;
  }

  BigDecimal apply(Transaction transaction, boolean bond) {
    if (BondFamily.hasBondMetadata(transaction)) {
      bondMetadata = true;
    }
    if (transaction.getTermMonths() != null) {
      lastTermMonths = transaction.getTermMonths();
    }
    TransactionType type = transaction.getTransactionType();
    if (type == TransactionType.BUY) {
      return buy(transaction);
    }
    return type == TransactionType.SELL ? sell(transaction, bond) : BigDecimal.ZERO;
  }

  private void requireSufficientQuantity(Transaction transaction) {
    if (transaction.getTransactionType() == TransactionType.SELL
        && currentQuantity.compareTo(transaction.getQuantity()) < 0) {
      throw new InsufficientPositionException(
          "Insufficient quantity: transaction on "
              + transaction.getExecutedAt()
              + " causes negative balance ("
              + currentQuantity.subtract(transaction.getQuantity())
              + ")");
    }
  }

  List<Lot> activeLots() {
    return lots.stream().filter(Lot::isOpen).toList();
  }

  List<Lot> allLots() {
    return List.copyOf(lots);
  }

  BigDecimal currentQuantity() {
    return currentQuantity;
  }

  BigDecimal realizedProfitBase() {
    return realizedProfitBase;
  }

  boolean hasBondMetadata() {
    return bondMetadata;
  }

  Integer lastTermMonths() {
    return lastTermMonths;
  }

  BigDecimal currentCostBase() {
    BigDecimal sum = BigDecimal.ZERO;
    for (Lot lot : lots) {
      if (lot.isOpen()) {
        sum = sum.add(lot.remainingCostBase());
      }
    }
    return sum;
  }

  BigDecimal currentAvgBuyPriceNative() {
    if (currentQuantity.signum() <= 0) {
      return BigDecimal.ZERO;
    }
    BigDecimal totalCostNative = BigDecimal.ZERO;
    for (Lot lot : lots) {
      if (lot.isOpen()) {
        totalCostNative = totalCostNative.add(lot.remainingCostNative());
      }
    }
    return totalCostNative.divide(currentQuantity, 6, RoundingMode.HALF_UP);
  }

  List<CashFlow> cashFlows() {
    return cashFlows;
  }

  List<TaxPolicy.Disposal> disposals() {
    return disposals;
  }

  private BigDecimal buy(Transaction transaction) {
    BigDecimal quantity = transaction.getQuantity();
    BigDecimal nativePrice = transaction.getPrice();
    BigDecimal commission = transaction.getCommission();
    BigDecimal exchangeRate = transaction.getExchangeRate();
    if (exchangeRate != null && exchangeRate.compareTo(BigDecimal.ONE) != 0 && exchangeRate.signum() > 0) {
      nativePrice = nativePrice.divide(exchangeRate, 6, RoundingMode.HALF_UP);
      commission = commission.divide(exchangeRate, 6, RoundingMode.HALF_UP);
    }
    BigDecimal costNative = nativePrice.multiply(quantity).add(commission);
    BigDecimal costBase = TransactionAmounts.buyCostBase(transaction);

    lots.add(new Lot(transaction, quantity, costNative, costBase, nativePrice));
    currentQuantity = currentQuantity.add(quantity);
    cashFlows.add(new CashFlow(-costBase.doubleValue(), transaction.getExecutedAt()));
    return costBase;
  }

  private BigDecimal sell(Transaction transaction, boolean bond) {
    BigDecimal requestedQuantity = transaction.getQuantity();
    BigDecimal soldQuantity = requestedQuantity.min(currentQuantity);
    if (soldQuantity.signum() <= 0) {
      return BigDecimal.ZERO;
    }

    BigDecimal proceedsBase = TransactionAmounts.proceedsBase(transaction);
    if (requestedQuantity.signum() > 0 && soldQuantity.compareTo(requestedQuantity) < 0) {
      proceedsBase = proceedsBase.multiply(soldQuantity).divide(requestedQuantity, 10, RoundingMode.HALF_UP);
    }
    BigDecimal matchedCostBase = BigDecimal.ZERO;
    BigDecimal toSell = soldQuantity;
    for (Lot lot : lots) {
      if (!lot.isOpen()) {
        continue;
      }
      BigDecimal lotQuantity = lot.remainingQuantity().min(toSell);
      BigDecimal lotProceeds =
          proceedsBase.multiply(lotQuantity).divide(soldQuantity, 10, RoundingMode.HALF_UP);
      matchedCostBase =
          matchedCostBase.add(lot.sell(transaction.getExecutedAt(), lotQuantity, lotProceeds));
      toSell = toSell.subtract(lotQuantity);
      if (toSell.signum() <= 0) {
        break;
      }
    }
    BigDecimal profitBase = proceedsBase.subtract(matchedCostBase);
    realizedProfitBase = realizedProfitBase.add(profitBase);
    disposals.add(new TaxPolicy.Disposal(transaction.getExecutedAt(), profitBase, bond));
    currentQuantity = currentQuantity.subtract(soldQuantity);
    cashFlows.add(new CashFlow(proceedsBase.doubleValue(), transaction.getExecutedAt()));
    return proceedsBase.negate();
  }

  static final class Lot {

    private record Deduction(LocalDateTime executedAt, BigDecimal quantity, BigDecimal proceedsBase) {

      boolean isAfter(LocalDate date) {
        return executedAt != null && executedAt.toLocalDate().isAfter(date);
      }
    }

    private final UUID transactionId;
    private final BigDecimal initialQuantity;
    private final BigDecimal initialCostNative;
    private final BigDecimal initialCostBase;
    private final BigDecimal nativeBuyPrice;
    private final BigDecimal transactionPrice;
    private final Currency transactionCurrency;
    private final LocalDateTime executedAt;
    private final BigDecimal bondRate;
    private final BigDecimal bondMargin;
    private final Integer termMonths;
    private final String seriesName;
    private final List<Deduction> deductions = new ArrayList<>();
    private BigDecimal remainingQuantity;

    Lot(
        Transaction transaction,
        BigDecimal quantity,
        BigDecimal costNative,
        BigDecimal costBase,
        BigDecimal nativeBuyPrice) {
      this.transactionId = transaction.getId();
      this.initialQuantity = quantity;
      this.remainingQuantity = quantity;
      this.initialCostNative = costNative;
      this.initialCostBase = costBase;
      this.nativeBuyPrice = nativeBuyPrice;
      this.transactionPrice = transaction.getPrice();
      this.transactionCurrency = transaction.getCurrency();
      this.executedAt = transaction.getExecutedAt();
      this.bondRate = transaction.getBondRate();
      this.bondMargin = transaction.getBondMargin();
      this.termMonths = transaction.getTermMonths();
      this.seriesName = BondFamily.normalizeSeries(transaction.getSeriesName());
    }

    UUID transactionId() {
      return transactionId;
    }

    BigDecimal initialQuantity() {
      return initialQuantity;
    }

    BigDecimal remainingQuantity() {
      return remainingQuantity;
    }

    BigDecimal initialCostNative() {
      return initialCostNative;
    }

    BigDecimal initialCostBase() {
      return initialCostBase;
    }

    BigDecimal nativeBuyPrice() {
      return nativeBuyPrice;
    }

    BigDecimal transactionPrice() {
      return transactionPrice;
    }

    Currency transactionCurrency() {
      return transactionCurrency;
    }

    LocalDateTime executedAt() {
      return executedAt;
    }

    BigDecimal bondRate() {
      return bondRate;
    }

    BigDecimal bondMargin() {
      return bondMargin;
    }

    Integer termMonths() {
      return termMonths;
    }

    String seriesName() {
      return seriesName;
    }

    boolean isOpen() {
      return remainingQuantity.signum() > 0;
    }

    BigDecimal remainingCostNative() {
      return proportionOfInitial(initialCostNative);
    }

    BigDecimal remainingCostBase() {
      return proportionOfInitial(initialCostBase);
    }

    BigDecimal quantityAt(LocalDate date) {
      if (date == null) {
        return remainingQuantity;
      }
      BigDecimal quantity = initialQuantity;
      for (Deduction deduction : deductions) {
        if (deduction.executedAt().toLocalDate().isBefore(date)) {
          quantity = quantity.subtract(deduction.quantity());
        }
      }
      return quantity.max(BigDecimal.ZERO);
    }

    boolean boughtAfter(LocalDate date) {
      return executedAt != null && executedAt.toLocalDate().isAfter(date);
    }

    BigDecimal soldQuantityAfter(LocalDate date) {
      return deductions.stream()
          .filter(deduction -> deduction.isAfter(date))
          .map(Deduction::quantity)
          .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    BigDecimal proceedsAfter(LocalDate date) {
      return deductions.stream()
          .filter(deduction -> deduction.isAfter(date))
          .map(Deduction::proceedsBase)
          .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    BigDecimal sell(LocalDateTime soldAt, BigDecimal quantity, BigDecimal proceedsBase) {
      BigDecimal deducted = remainingQuantity.min(quantity);
      BigDecimal costPortion = initialQuantity.signum() > 0
          ? initialCostBase.multiply(deducted).divide(initialQuantity, 10, RoundingMode.HALF_UP)
          : BigDecimal.ZERO;
      if (deducted.signum() > 0) {
        deductions.add(new Deduction(soldAt, deducted, proceedsBase));
      }
      remainingQuantity = remainingQuantity.subtract(deducted);
      return costPortion;
    }

    private BigDecimal proportionOfInitial(BigDecimal initialAmount) {
      if (initialQuantity.signum() <= 0) {
        return BigDecimal.ZERO;
      }
      return initialAmount
          .multiply(remainingQuantity)
          .divide(initialQuantity, 10, RoundingMode.HALF_UP);
    }
  }
}
