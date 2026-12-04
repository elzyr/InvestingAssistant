package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.util.Comparator;
import pl.investassist.portfolio.entity.Transaction;
import pl.investassist.portfolio.enums.TransactionType;

public final class TransactionAmounts {

  public static final Comparator<Transaction> TX_ORDER =
      Comparator.comparing(Transaction::getExecutedAt)
          .thenComparingInt(TransactionAmounts::typeRank)
          .thenComparing(Transaction::getId, Comparator.nullsLast(Comparator.naturalOrder()));

  private TransactionAmounts() {}

  public static BigDecimal netTotal(
      TransactionType type, BigDecimal price, BigDecimal quantity, BigDecimal commission) {
    BigDecimal gross = price.multiply(quantity);
    return type == TransactionType.BUY ? gross.add(commission) : gross.subtract(commission);
  }

  static BigDecimal buyCostBase(Transaction transaction) {
    return baseAmount(transaction, TransactionType.BUY);
  }

  static BigDecimal proceedsBase(Transaction transaction) {
    return baseAmount(transaction, TransactionType.SELL);
  }

  static BigDecimal dividendTaxBase(Transaction transaction) {
    BigDecimal feePct = transaction.getFxFeePct();
    BigDecimal rate = transaction.getExchangeRateToBase();
    if (feePct != null && feePct.signum() > 0 && rate != null && rate.signum() > 0) {
      return netTotal(
              transaction.getTransactionType(),
              transaction.getPrice(),
              transaction.getQuantity(),
              transaction.getCommission())
          .multiply(rate);
    }
    return proceedsBase(transaction);
  }

  private static BigDecimal baseAmount(Transaction transaction, TransactionType type) {
    if (transaction == null) {
      return BigDecimal.ZERO;
    }
    if (transaction.getBaseAmount() != null) {
      return transaction.getBaseAmount();
    }
    BigDecimal net = netTotal(
        type, transaction.getPrice(), transaction.getQuantity(), transaction.getCommission());
    BigDecimal rateToBase = transaction.getExchangeRateToBase();
    return rateToBase != null && rateToBase.signum() > 0 ? net.multiply(rateToBase) : net;
  }

  private static int typeRank(Transaction transaction) {
    TransactionType type = transaction.getTransactionType();
    if (type == TransactionType.BUY) {
      return 0;
    }
    return type == TransactionType.DIVIDEND ? 2 : 1;
  }
}
