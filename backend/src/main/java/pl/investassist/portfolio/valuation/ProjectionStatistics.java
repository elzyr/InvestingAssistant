package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import pl.investassist.portfolio.dto.response.PortfolioValuationResponse.ValuationPositionDto;
import pl.investassist.portfolio.dto.response.PortfolioValuationResponse.ValuationSubPositionDto;

/** Projection-only statistics derived from a valued snapshot. */
final class ProjectionStatistics {

  // Bond term assumed when the family is not in the BondFamily catalogue
  private static final int DEFAULT_BOND_TERM_MONTHS = 36;

  private record BondYieldStats(
      BigDecimal weightedNumerator,
      BigDecimal weightedDenominator,
      BigDecimal indexedNumerator,
      BigDecimal indexedDenominator) {

    static BondYieldStats empty() {
      return new BondYieldStats(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
    }

    BondYieldStats plus(BondYieldStats other) {
      return new BondYieldStats(
          weightedNumerator.add(other.weightedNumerator),
          weightedDenominator.add(other.weightedDenominator),
          indexedNumerator.add(other.indexedNumerator),
          indexedDenominator.add(other.indexedDenominator));
    }
  }

  private ProjectionStatistics() {}

  static ValuationEngine.ProjectionSeed seed(
      PortfolioSnapshot snapshot,
      List<ValuationPositionDto> positions,
      LocalDate today,
      BigDecimal currentCpi) {
    BigDecimal equityTotal = snapshot.equityValue();
    List<ValuationEngine.EquityWeight> equityWeights = new ArrayList<>();
    BondYieldStats yields = BondYieldStats.empty();
    for (Holding holding : snapshot.holdings()) {
      if (holding instanceof Holding.Equity equity && equity.open() != null) {
        equityWeights.add(equityWeight(equity, equityTotal));
      } else if (holding instanceof Holding.Bond bond && !bond.openLots().isEmpty()) {
        yields = yields.plus(yields(bond));
      }
    }
    return new ValuationEngine.ProjectionSeed(
        Rounding.scale(snapshot.grossTotalValue(), 2),
        Rounding.scale(snapshot.bondValue(), 2),
        Rounding.scale(snapshot.totalInvested(), 2),
        averageYield(
            yields.weightedNumerator().subtract(yields.indexedNumerator()),
            yields.weightedDenominator().subtract(yields.indexedDenominator())),
        averageYield(yields.indexedNumerator(), yields.indexedDenominator()),
        currentCpi != null ? Rounding.scale(currentCpi, 2) : null,
        List.copyOf(equityWeights),
        bondComposition(positions, today));
  }

  private static ValuationEngine.BondComposition bondComposition(
      List<ValuationPositionDto> positions, LocalDate today) {
    BigDecimal fixedValue = BigDecimal.ZERO;
    BigDecimal indexedValue = BigDecimal.ZERO;
    BigDecimal termMonthsWeighted = BigDecimal.ZERO;
    BigDecimal remainingMonthsWeighted = BigDecimal.ZERO;
    for (ValuationPositionDto position : positions) {
      if (position.bondFamily() == null || position.valueBase().signum() <= 0) {
        continue;
      }
      BondFamily bondFamily = BondFamily.find(position.bondFamily()).orElse(null);
      BigDecimal value = position.valueBase();
      if (bondFamily != null && bondFamily.isInflationIndexed()) {
        indexedValue = indexedValue.add(value);
      } else {
        fixedValue = fixedValue.add(value);
      }
      int termMonths = bondFamily != null ? bondFamily.termMonths() : DEFAULT_BOND_TERM_MONTHS;
      termMonthsWeighted = termMonthsWeighted.add(value.multiply(BigDecimal.valueOf(termMonths)));
      if (position.subPositions().isEmpty()) {
        remainingMonthsWeighted = remainingMonthsWeighted.add(value.multiply(BigDecimal.valueOf(termMonths)));
        continue;
      }
      for (ValuationSubPositionDto sub : position.subPositions()) {
        if (sub.valueBase() != null && sub.valueBase().signum() > 0 && sub.date() != null) {
          long elapsed = Math.max(0L, ChronoUnit.MONTHS.between(sub.date(), today));
          long remaining = Math.max(1L, termMonths - elapsed);
          remainingMonthsWeighted =
              remainingMonthsWeighted.add(sub.valueBase().multiply(BigDecimal.valueOf(remaining)));
        }
      }
    }
    BigDecimal totalBondValue = fixedValue.add(indexedValue);
    if (totalBondValue.signum() <= 0) {
      return new ValuationEngine.BondComposition(fixedValue, indexedValue, null, null);
    }
    return new ValuationEngine.BondComposition(
        fixedValue,
        indexedValue,
        termMonthsWeighted.divide(totalBondValue, 0, RoundingMode.HALF_UP).intValue(),
        Math.max(1, remainingMonthsWeighted.divide(totalBondValue, 0, RoundingMode.HALF_UP).intValue()));
  }

  private static ValuationEngine.EquityWeight equityWeight(Holding.Equity holding, BigDecimal equityTotal) {
    Holding.OpenPosition open = holding.open();
    BigDecimal value = Rounding.scale(holding.grossValue(), 2);
    return new ValuationEngine.EquityWeight(
        holding.symbol(),
        holding.name(),
        holding.categoryCode(),
        open.quoteCurrency(),
        value,
        ValuationPositions.share(value, equityTotal));
  }

  private static BondYieldStats yields(Holding.Bond holding) {
    boolean indexed = BondFamily.find(holding.symbol())
        .map(BondFamily::isInflationIndexed)
        .orElse(false);
    BigDecimal weightedNumerator = BigDecimal.ZERO;
    BigDecimal weightedDenominator = BigDecimal.ZERO;
    BigDecimal indexedNumerator = BigDecimal.ZERO;
    BigDecimal indexedDenominator = BigDecimal.ZERO;
    for (Holding.OpenLot lot : holding.openLots()) {
      if (lot.annualYieldPct() == null) {
        continue;
      }
      BigDecimal weighted = lot.valueBase().multiply(lot.annualYieldPct());
      weightedNumerator = weightedNumerator.add(weighted);
      weightedDenominator = weightedDenominator.add(lot.valueBase());
      if (indexed) {
        indexedNumerator = indexedNumerator.add(weighted);
        indexedDenominator = indexedDenominator.add(lot.valueBase());
      }
    }
    return new BondYieldStats(weightedNumerator, weightedDenominator, indexedNumerator, indexedDenominator);
  }

  private static BigDecimal averageYield(BigDecimal numerator, BigDecimal denominator) {
    return denominator.signum() > 0 ? numerator.divide(denominator, 2, RoundingMode.HALF_UP) : null;
  }
}
