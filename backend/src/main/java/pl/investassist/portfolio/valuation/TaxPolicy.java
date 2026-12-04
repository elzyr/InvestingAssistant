package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public final class TaxPolicy {

  public static final BigDecimal BELKA_RATE = new BigDecimal("0.19");
  private static final BigDecimal HALF = new BigDecimal("0.50");
  private static final int LOSS_CARRY_YEARS = 5;

  private static final class LossBucket {
    private final int year;
    private final BigDecimal originalLoss;
    private BigDecimal remainingLoss;

    private LossBucket(int year, BigDecimal originalLoss) {
      this.year = year;
      this.originalLoss = originalLoss;
      this.remainingLoss = originalLoss;
    }
  }

  private TaxPolicy() {}

  record Disposal(LocalDateTime executedAt, BigDecimal profitBase, boolean bond) {}

  record InterestPayout(LocalDateTime executedAt, BigDecimal grossBase, BigDecimal withholdingTaxPct) {}

  record OpenGains(
      BigDecimal grossValue, BigDecimal costBase, BigDecimal bondTaxableGain, BigDecimal bondNetGain) {}

  record PortfolioTax(
      BigDecimal settledCapitalTax,
      BigDecimal settledArt30aTax,
      BigDecimal settledTax,
      BigDecimal hypotheticalOpenTax,
      BigDecimal totalTax,
      List<CashFlow> settledTaxFlows) {

    static PortfolioTax none() {
      return new PortfolioTax(
          BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, List.of());
    }
  }

  record PositionTax(
      BigDecimal grossProfit,
      BigDecimal openTax,
      BigDecimal settledTax,
      BigDecimal totalTax,
      BigDecimal netProfit,
      BigDecimal netValue) {}

  static BigDecimal belka(BigDecimal grossProfit) {
    if (grossProfit == null || grossProfit.signum() <= 0) {
      return BigDecimal.ZERO;
    }
    return grossProfit.multiply(BELKA_RATE);
  }

  static BigDecimal belka(BigDecimal grossProfit, boolean taxApplies) {
    return taxApplies ? belka(grossProfit) : BigDecimal.ZERO;
  }

  static BigDecimal positionOpenTax(BigDecimal grossValue, BigDecimal costBase, boolean taxApplies) {
    if (!taxApplies || grossValue.signum() <= 0) {
      return BigDecimal.ZERO;
    }
    return belka(grossValue.subtract(costBase)).min(grossValue);
  }

  static BigDecimal art30aTax(BigDecimal grossBase, BigDecimal withholdingTaxPct) {
    if (grossBase == null || grossBase.signum() <= 0) {
      return BigDecimal.ZERO;
    }
    return grossBase.multiply(BELKA_RATE.max(normalizeWhtRate(withholdingTaxPct)));
  }

  static PortfolioTax portfolioTax(
      List<Disposal> disposals,
      List<InterestPayout> payouts,
      OpenGains openGains,
      int liquidationYear) {
    List<CashFlow> settledTaxFlows = new ArrayList<>();
    BigDecimal art30aTax = bondDisposalTax(disposals, settledTaxFlows);

    TreeMap<Integer, BigDecimal> capitalByYear = capitalProfitByYear(disposals, liquidationYear);
    Map<Integer, LocalDateTime> latestDisposalByYear = latestDisposalByYear(disposals);
    BigDecimal settledCapitalTax = BigDecimal.ZERO;
    for (Map.Entry<Integer, BigDecimal> entry : capitalTaxByYear(capitalByYear).entrySet()) {
      settledCapitalTax = settledCapitalTax.add(entry.getValue());
      LocalDateTime taxDate = latestDisposalByYear.get(entry.getKey());
      if (taxDate != null) {
        settledTaxFlows.add(new CashFlow(-entry.getValue().doubleValue(), taxDate));
      }
    }

    art30aTax = art30aTax.add(payoutTax(payouts, settledTaxFlows));
    BigDecimal settledTax = settledCapitalTax.add(art30aTax);
    BigDecimal openTax = hypotheticalOpenTax(openGains, capitalByYear, settledCapitalTax, liquidationYear);
    return new PortfolioTax(
        settledCapitalTax,
        art30aTax,
        settledTax,
        openTax,
        settledTax.add(openTax),
        List.copyOf(settledTaxFlows));
  }

  static PositionTax positionTax(
      BigDecimal valueBase,
      BigDecimal investedBase,
      BigDecimal realizedProfitBase,
      BigDecimal dividendsBase,
      BigDecimal explicitDividendTax,
      boolean taxApplies) {
    BigDecimal grossProfit = valueBase.subtract(investedBase).add(realizedProfitBase).add(dividendsBase);
    BigDecimal openTax = positionOpenTax(valueBase, investedBase, taxApplies);
    BigDecimal dividendTax = !taxApplies
        ? BigDecimal.ZERO
        : (explicitDividendTax != null ? explicitDividendTax : belka(dividendsBase));
    BigDecimal settledTax = belka(realizedProfitBase, taxApplies).add(dividendTax);
    BigDecimal totalTax = openTax.add(settledTax);
    return new PositionTax(
        grossProfit,
        openTax,
        settledTax,
        totalTax,
        grossProfit.subtract(totalTax),
        valueBase.subtract(openTax).max(BigDecimal.ZERO));
  }

  private static BigDecimal normalizeWhtRate(BigDecimal withholdingTaxPct) {
    if (withholdingTaxPct == null) {
      return BigDecimal.ZERO;
    }
    return withholdingTaxPct
        .divide(Rounding.HUNDRED, 6, RoundingMode.HALF_UP)
        .max(BigDecimal.ZERO)
        .min(BigDecimal.ONE);
  }

  private static BigDecimal bondDisposalTax(List<Disposal> disposals, List<CashFlow> taxFlows) {
    BigDecimal total = BigDecimal.ZERO;
    for (Disposal disposal : disposals) {
      if (!disposal.bond() || disposal.profitBase() == null) {
        continue;
      }
      BigDecimal bondTax = belka(disposal.profitBase());
      if (bondTax.signum() > 0) {
        total = total.add(bondTax);
        if (disposal.executedAt() != null) {
          taxFlows.add(new CashFlow(-bondTax.doubleValue(), disposal.executedAt()));
        }
      }
    }
    return total;
  }

  private static BigDecimal payoutTax(List<InterestPayout> payouts, List<CashFlow> taxFlows) {
    BigDecimal total = BigDecimal.ZERO;
    for (InterestPayout payout : payouts) {
      BigDecimal payoutTax = art30aTax(payout.grossBase(), payout.withholdingTaxPct());
      total = total.add(payoutTax);
      if (payoutTax.signum() > 0 && payout.executedAt() != null) {
        taxFlows.add(new CashFlow(-payoutTax.doubleValue(), payout.executedAt()));
      }
    }
    return total;
  }

  private static TreeMap<Integer, BigDecimal> capitalProfitByYear(
      List<Disposal> disposals, int liquidationYear) {
    TreeMap<Integer, BigDecimal> byYear = new TreeMap<>();
    for (Disposal disposal : disposals) {
      if (disposal.bond() || disposal.profitBase() == null) {
        continue;
      }
      int year = disposal.executedAt() != null ? disposal.executedAt().getYear() : liquidationYear;
      byYear.merge(year, disposal.profitBase(), BigDecimal::add);
    }
    return byYear;
  }

  private static Map<Integer, LocalDateTime> latestDisposalByYear(List<Disposal> disposals) {
    Map<Integer, LocalDateTime> byYear = new TreeMap<>();
    for (Disposal disposal : disposals) {
      if (!disposal.bond() && disposal.profitBase() != null && disposal.executedAt() != null) {
        byYear.merge(
            disposal.executedAt().getYear(),
            disposal.executedAt(),
            (first, second) -> first.isAfter(second) ? first : second);
      }
    }
    return byYear;
  }

  private static BigDecimal hypotheticalOpenTax(
      OpenGains openGains,
      TreeMap<Integer, BigDecimal> capitalByYear,
      BigDecimal settledCapitalTax,
      int liquidationYear) {
    BigDecimal grossValue = openGains.grossValue().max(BigDecimal.ZERO);
    BigDecimal bondTaxableGain = openGains.bondTaxableGain().max(BigDecimal.ZERO);
    BigDecimal capitalGain = grossValue
        .subtract(openGains.costBase())
        .subtract(openGains.bondNetGain())
        .max(BigDecimal.ZERO);
    // Art. 30a bond interest cannot be offset by capital losses
    BigDecimal openTax =
        belka(bondTaxableGain).add(belka(capitalGain)).min(grossValue);
    if (capitalGain.signum() > 0) {
      TreeMap<Integer, BigDecimal> liquidated = new TreeMap<>(capitalByYear);
      liquidated.merge(liquidationYear, capitalGain, BigDecimal::add);
      BigDecimal extraTax = capitalTaxByYear(liquidated).values().stream()
          .reduce(BigDecimal.ZERO, BigDecimal::add)
          .subtract(settledCapitalTax);
      BigDecimal lossRelief = belka(capitalGain).subtract(extraTax).max(BigDecimal.ZERO);
      openTax = openTax.subtract(lossRelief).max(BigDecimal.ZERO);
    }
    return openTax;
  }

  private static TreeMap<Integer, BigDecimal> capitalTaxByYear(TreeMap<Integer, BigDecimal> capitalByYear) {
    List<LossBucket> losses = new ArrayList<>();
    TreeMap<Integer, BigDecimal> taxByYear = new TreeMap<>();
    for (Map.Entry<Integer, BigDecimal> entry : capitalByYear.entrySet()) {
      int year = entry.getKey();
      BigDecimal netGain = entry.getValue();
      if (netGain.signum() < 0) {
        losses.add(new LossBucket(year, netGain.abs()));
      } else if (netGain.signum() > 0) {
        BigDecimal yearTax = belka(offsetWithLosses(netGain, year, losses));
        if (yearTax.signum() > 0) {
          taxByYear.put(year, yearTax);
        }
      }
    }
    return taxByYear;
  }

  private static BigDecimal offsetWithLosses(BigDecimal gain, int year, List<LossBucket> losses) {
    BigDecimal remainingGain = gain;
    for (LossBucket bucket : losses) {
      boolean usable = bucket.year >= year - LOSS_CARRY_YEARS
          && bucket.year < year
          && bucket.remainingLoss.signum() > 0;
      if (!usable) {
        continue;
      }
      BigDecimal maxAnnual = bucket.originalLoss.multiply(HALF);
      BigDecimal available = bucket.remainingLoss.min(maxAnnual).min(remainingGain);
      if (available.signum() > 0) {
        bucket.remainingLoss = bucket.remainingLoss.subtract(available);
        remainingGain = remainingGain.subtract(available);
        if (remainingGain.signum() <= 0) {
          break;
        }
      }
    }
    return remainingGain;
  }
}
