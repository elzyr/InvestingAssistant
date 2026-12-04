package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

final class PortfolioSnapshot {

  record CategoryTotals(
      String categoryCode,
      BigDecimal invested,
      BigDecimal currentValue,
      BigDecimal profitGross,
      BigDecimal profitNet) {

    CategoryTotals plus(CategoryTotals other) {
      return new CategoryTotals(
          categoryCode,
          invested.add(other.invested),
          currentValue.add(other.currentValue),
          profitGross.add(other.profitGross),
          profitNet.add(other.profitNet));
    }
  }

  private final List<Holding> holdings;
  private final Map<String, TaxPolicy.PositionTax> taxByKey = new LinkedHashMap<>();
  private final TaxPolicy.PortfolioTax portfolioTax;
  private final boolean taxApplies;
  private final BigDecimal ledgerDividends;
  private final BigDecimal externalFlow;
  private final List<CashFlow> netCashFlows;
  private final List<InflationHurdle.CostLot> activeCostLots;

  private PortfolioSnapshot(
      List<Holding> holdings, Ledger ledger, HoldingValuer.Context context) {
    this.holdings = holdings;
    this.taxApplies = context.taxApplies();
    this.ledgerDividends = ledger.totalDividends();
    this.activeCostLots = ledger.activeCostLots();
    this.externalFlow = ledger.cumulativeExternalCashFlow().subtract(couponsTotal());

    List<TaxPolicy.InterestPayout> couponPayouts = new ArrayList<>();
    for (Holding holding : holdings) {
      couponPayouts.addAll(holding.coupons());
    }
    TaxPolicy.PortfolioTax tax = TaxPolicy.PortfolioTax.none();
    if (taxApplies) {
      List<TaxPolicy.InterestPayout> payouts = new ArrayList<>(ledger.interestPayouts());
      payouts.addAll(couponPayouts);
      tax = TaxPolicy.portfolioTax(
          ledger.disposals(), payouts, openGains(holdings), context.date().getYear());
    }
    this.portfolioTax = tax;

    for (Holding holding : holdings) {
      taxByKey.put(holding.key(), holding.tax(taxApplies));
    }

    List<CashFlow> flows = new ArrayList<>(ledger.cashFlows());
    for (TaxPolicy.InterestPayout payout : couponPayouts) {
      flows.add(new CashFlow(payout.grossBase().doubleValue(), payout.executedAt()));
    }
    flows.addAll(tax.settledTaxFlows());
    this.netCashFlows = flows;
  }

  static PortfolioSnapshot of(Ledger ledger, HoldingValuer.Context context) {
    Map<String, Holding> byKey = new LinkedHashMap<>();
    for (Map.Entry<Ledger.PositionKey, Position> entry : ledger.positions().entrySet()) {
      Holding holding = HoldingValuer.value(entry.getKey(), entry.getValue(), ledger, context);
      byKey.merge(holding.key(), holding, Holding::merge);
    }
    DividendAllocation.attach(byKey, ledger, context);
    return new PortfolioSnapshot(new ArrayList<>(byKey.values()), ledger, context);
  }

  List<Holding> holdings() {
    return holdings;
  }

  TaxPolicy.PositionTax taxOf(Holding holding) {
    return taxByKey.get(holding.key());
  }

  BigDecimal displayValueOf(Holding holding) {
    return taxApplies ? taxOf(holding).netValue() : holding.grossValue();
  }

  BigDecimal equityValue() {
    return sum(holding -> holding instanceof Holding.Bond ? BigDecimal.ZERO : holding.grossValue());
  }

  BigDecimal bondValue() {
    return sum(holding -> holding instanceof Holding.Bond ? holding.grossValue() : BigDecimal.ZERO);
  }

  BigDecimal grossTotalValue() {
    return sum(Holding::grossValue);
  }

  BigDecimal totalInvested() {
    return sum(Holding::costBase);
  }

  BigDecimal totalDailyChange() {
    return sum(holding -> holding instanceof Holding.Equity equity && equity.open() != null
        ? equity.open().dailyChange()
        : BigDecimal.ZERO);
  }

  BigDecimal couponsTotal() {
    BigDecimal total = BigDecimal.ZERO;
    for (Holding holding : holdings) {
      for (TaxPolicy.InterestPayout payout : holding.coupons()) {
        total = total.add(payout.grossBase());
      }
    }
    return total;
  }

  BigDecimal totalDividends() {
    return ledgerDividends.add(couponsTotal());
  }

  BigDecimal grossProfit() {
    return grossTotalValue().subtract(totalInvested()).add(totalDividends()).add(sum(Holding::realizedProfit));
  }

  BigDecimal totalTax() {
    return portfolioTax.totalTax();
  }

  BigDecimal netProfit() {
    return grossProfit().subtract(totalTax());
  }

  BigDecimal displayValue() {
    return taxApplies ? grossTotalValue().subtract(portfolioTax.hypotheticalOpenTax()) : grossTotalValue();
  }

  BigDecimal settledTax() {
    return portfolioTax.settledTax();
  }

  boolean degraded() {
    return holdings.stream().anyMatch(Holding::degraded);
  }

  Map<String, CategoryTotals> categoryTotals() {
    Map<String, CategoryTotals> categories = new LinkedHashMap<>();
    for (Holding holding : holdings) {
      TaxPolicy.PositionTax holdingTax = taxOf(holding);
      categories.merge(
          holding.categoryCode(),
          new CategoryTotals(
              holding.categoryCode(),
              holding.costBase(),
              displayValueOf(holding),
              holdingTax.grossProfit(),
              holdingTax.netProfit()),
          CategoryTotals::plus);
    }
    return categories;
  }

  /** Cumulative deposits net of withdrawals, excluding income paid out as coupons. */
  BigDecimal externalFlow() {
    return externalFlow;
  }

  List<CashFlow> netCashFlows() {
    return netCashFlows;
  }

  List<InflationHurdle.CostLot> activeCostLots() {
    return activeCostLots;
  }

  private BigDecimal sum(Function<Holding, BigDecimal> amount) {
    BigDecimal total = BigDecimal.ZERO;
    for (Holding holding : holdings) {
      total = total.add(amount.apply(holding));
    }
    return total;
  }

  private static TaxPolicy.OpenGains openGains(List<Holding> holdings) {
    BigDecimal grossValue = BigDecimal.ZERO;
    BigDecimal invested = BigDecimal.ZERO;
    BigDecimal taxableGain = BigDecimal.ZERO;
    BigDecimal netGain = BigDecimal.ZERO;
    for (Holding holding : holdings) {
      grossValue = grossValue.add(holding.grossValue());
      invested = invested.add(holding.costBase());
      if (holding instanceof Holding.Bond bond) {
        for (Holding.OpenLot lot : bond.openLots()) {
          taxableGain = taxableGain.add(lot.gain().max(BigDecimal.ZERO));
          netGain = netGain.add(lot.gain());
        }
      }
    }
    return new TaxPolicy.OpenGains(grossValue, invested, taxableGain, netGain);
  }
}
