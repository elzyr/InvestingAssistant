package pl.investassist.portfolio.valuation;

import java.util.List;
import pl.investassist.portfolio.entity.Portfolio;
import pl.investassist.portfolio.entity.Transaction;

public record ValuationInput(
    Portfolio portfolio, List<Transaction> transactions, MarketSnapshot market, TaxMode taxMode) {

  public ValuationInput {
    transactions = transactions.stream().sorted(TransactionAmounts.TX_ORDER).toList();
  }

  String baseCurrency() {
    return portfolio.getBaseCurrency() != null ? portfolio.getBaseCurrency().name() : "PLN";
  }

  boolean appliesTax() {
    return taxMode.appliesTax();
  }
}
