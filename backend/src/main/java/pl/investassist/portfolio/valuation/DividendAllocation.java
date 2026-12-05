package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

final class DividendAllocation {

  private static final int SHARE_SCALE = 10;

  private DividendAllocation() {}

  /** Attaches ledger dividends to holdings: scoped, shared bond, then orphaned ones. */
  static void attach(
      Map<String, Holding> byKey, Ledger ledger, HoldingValuer.Context context) {
    Map<Ledger.DividendKey, Ledger.Dividends> remaining = new LinkedHashMap<>(ledger.dividends());
    for (Map.Entry<String, Holding> entry : byKey.entrySet()) {
      entry.setValue(withScoped(entry.getValue(), remaining));
    }
    allocateSharedBondDividends(byKey, remaining);
    for (Map.Entry<Ledger.DividendKey, Ledger.Dividends> orphan : new ArrayList<>(remaining.entrySet())) {
      Ledger.Dividends dividends = orphan.getValue();
      if (dividends.amount().signum() == 0) {
        continue;
      }
      Ledger.Dividends withoutFlows =
          new Ledger.Dividends(dividends.amount(), dividends.tax(), List.of(), List.of());
      Holding orphanHolding = HoldingValuer.dividendOnly(orphan.getKey(), withoutFlows, context);
      byKey.merge(orphanHolding.key(), orphanHolding, Holding::merge);
    }
  }

  private static Holding withScoped(
      Holding holding, Map<Ledger.DividendKey, Ledger.Dividends> remaining) {
    Holding result = holding;
    if (holding instanceof Holding.Bond bond) {
      for (UUID instrumentId : bond.instrumentIds()) {
        result = result.withDividends(take(new Ledger.DividendKey(instrumentId, bond.symbol()), remaining));
      }
    } else if (holding instanceof Holding.Equity equity) {
      result = result.withDividends(take(new Ledger.DividendKey(equity.instrumentId(), null), remaining));
    }
    return result;
  }

  private static Ledger.Dividends take(
      Ledger.DividendKey key, Map<Ledger.DividendKey, Ledger.Dividends> remaining) {
    Ledger.Dividends dividends = remaining.remove(key);
    return dividends != null ? dividends : Ledger.Dividends.NONE;
  }

  private static void allocateSharedBondDividends(
      Map<String, Holding> byKey, Map<Ledger.DividendKey, Ledger.Dividends> remaining) {
    Set<UUID> bondInstrumentIds = new LinkedHashSet<>();
    for (Holding holding : byKey.values()) {
      if (holding instanceof Holding.Bond bond) {
        bondInstrumentIds.addAll(bond.instrumentIds());
      }
    }
    for (UUID instrumentId : bondInstrumentIds) {
      Ledger.Dividends shared = take(new Ledger.DividendKey(instrumentId, null), remaining);
      if (shared.amount().signum() == 0 && shared.flows().isEmpty()) {
        continue;
      }
      List<Holding> sharing = byKey.values().stream()
          .filter(holding -> holding instanceof Holding.Bond bond && bond.instrumentIds().contains(instrumentId))
          .toList();
      if (sharing.isEmpty()) {
        continue;
      }
      List<BigDecimal> shares = shares(sharing);
      List<BigDecimal> amounts = split(shared.amount(), shares);
      List<BigDecimal> taxes = split(shared.tax(), shares);
      for (int index = 0; index < sharing.size(); index++) {
        Holding target = sharing.get(index);
        byKey.put(
            target.key(),
            target.withDividends(shared.scaled(amounts.get(index), taxes.get(index), shares.get(index).doubleValue())));
      }
    }
  }

  private static List<BigDecimal> shares(List<Holding> items) {
    int count = items.size();
    if (count == 1) {
      return List.of(BigDecimal.ONE);
    }
    List<BigDecimal> weights = weights(items, Holding::grossValue);
    BigDecimal sum = sumOf(weights);
    if (sum.signum() <= 0) {
      weights = weights(items, Holding::costBase);
      sum = sumOf(weights);
    }
    List<BigDecimal> shares = new ArrayList<>(count);
    for (BigDecimal weight : weights) {
      shares.add(sum.signum() > 0
          ? weight.divide(sum, SHARE_SCALE, RoundingMode.HALF_UP)
          : BigDecimal.ONE.divide(BigDecimal.valueOf(count), SHARE_SCALE, RoundingMode.HALF_UP));
    }
    return shares;
  }

  private static List<BigDecimal> weights(List<Holding> items, Function<Holding, BigDecimal> weight) {
    return items.stream().map(item -> weight.apply(item).max(BigDecimal.ZERO)).toList();
  }

  private static BigDecimal sumOf(List<BigDecimal> values) {
    return values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  // The last part takes the remainder so parts always sum to the total
  private static List<BigDecimal> split(BigDecimal total, List<BigDecimal> shares) {
    int count = shares.size();
    List<BigDecimal> parts = new ArrayList<>(count);
    BigDecimal allocated = BigDecimal.ZERO;
    for (int i = 0; i < count; i++) {
      BigDecimal part;
      if (total == null) {
        part = BigDecimal.ZERO;
      } else if (i == count - 1) {
        part = total.subtract(allocated);
      } else {
        part = total.multiply(shares.get(i)).setScale(4, RoundingMode.HALF_UP);
      }
      allocated = allocated.add(part);
      parts.add(part);
    }
    return parts;
  }
}
