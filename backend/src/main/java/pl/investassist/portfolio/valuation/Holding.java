package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import pl.investassist.instrument.enums.InstrumentType;

sealed interface Holding permits Holding.Equity, Holding.Bond {

  /** Stable id used by the JSON contract and rankings: "INST:uuid" or "BOND:family". */
  String key();

  String name();

  String symbol();

  String categoryCode();

  BigDecimal grossValue();

  BigDecimal costBase();

  BigDecimal realizedProfit();

  BigDecimal income();

  /** Equities: dividend tax; bonds: Belka on coupons plus dividend tax. */
  BigDecimal incomeTax();

  Ledger.Dividends dividends();

  List<TaxPolicy.InterestPayout> coupons();

  List<CashFlow> positionFlows();

  LocalDateTime lastSaleDate();

  boolean degraded();

  DayMove dayMove();

  Holding withDividends(Ledger.Dividends additional);

  Holding merge(Holding other);

  default TaxPolicy.PositionTax tax(boolean taxApplies) {
    return TaxPolicy.positionTax(
        grossValue(), costBase(), realizedProfit(), income(), incomeTax(), taxApplies);
  }

  default Double xirr(TaxPolicy.PositionTax tax, boolean taxApplies, LocalDateTime now) {
    List<CashFlow> flows = new ArrayList<>(positionFlows());
    for (TaxPolicy.InterestPayout payout : coupons()) {
      flows.add(new CashFlow(payout.grossBase().doubleValue(), payout.executedAt()));
    }
    flows.addAll(dividends().flows());
    if (taxApplies) {
      for (TaxPolicy.InterestPayout payout : coupons()) {
        BigDecimal couponTax = TaxPolicy.belka(payout.grossBase());
        if (couponTax.signum() > 0) {
          flows.add(new CashFlow(-couponTax.doubleValue(), payout.executedAt()));
        }
      }
      flows.addAll(dividends().taxFlows());
    }
    BigDecimal disposalTax = TaxPolicy.belka(realizedProfit(), taxApplies);
    LocalDateTime taxDate = lastSaleDate() != null ? lastSaleDate() : now;
    return Xirr.forHolding(
        Xirr.withTaxOutflow(flows, disposalTax, taxDate), tax.netValue().doubleValue(), now);
  }

  record OpenPosition(
      UUID instrumentId,
      InstrumentType type,
      String quoteCurrency,
      boolean priceUnavailable,
      boolean priceStale,
      BigDecimal quantity,
      BigDecimal averageBuyPriceNative,
      BigDecimal unitPriceNative,
      BigDecimal fxRate,
      BigDecimal dailyChangePercent,
      List<Position.Lot> activeLots) {}

  record CouponValue(LocalDate date, BigDecimal grossBase) {}

  record OpenLot(
      Position.Lot lot,
      BigDecimal valueBase,
      BigDecimal costBase,
      BigDecimal annualYieldPct,
      List<CouponValue> coupons) {

    BigDecimal gain() {
      return valueBase.subtract(costBase);
    }
  }

  record Equity(
      UUID instrumentId,
      String name,
      String symbol,
      String categoryCode,
      BigDecimal costBase,
      BigDecimal realizedProfit,
      Ledger.Dividends dividends,
      List<CashFlow> positionFlows,
      LocalDateTime lastSaleDate,
      OpenPosition open,
      DayMove dayMove) implements Holding {

    @Override
    public String key() {
      return "INST:" + instrumentId;
    }

    @Override
    public BigDecimal grossValue() {
      return open == null
          ? BigDecimal.ZERO
          : open.quantity().multiply(open.unitPriceNative()).multiply(open.fxRate());
    }

    @Override
    public BigDecimal income() {
      return dividends.amount();
    }

    @Override
    public BigDecimal incomeTax() {
      return dividends.tax();
    }

    @Override
    public List<TaxPolicy.InterestPayout> coupons() {
      return List.of();
    }

    @Override
    public boolean degraded() {
      return open != null && open.priceUnavailable();
    }

    @Override
    public Equity withDividends(Ledger.Dividends additional) {
      return new Equity(
          instrumentId,
          name,
          symbol,
          categoryCode,
          costBase,
          realizedProfit,
          dividends.plus(additional),
          positionFlows,
          lastSaleDate,
          open,
          dayMove);
    }

    @Override
    public Equity merge(Holding other) {
      Equity second = (Equity) other;
      return new Equity(
          instrumentId,
          name,
          symbol,
          categoryCode,
          costBase.add(second.costBase),
          realizedProfit.add(second.realizedProfit),
          dividends.plus(second.dividends),
          Ledger.concat(positionFlows, second.positionFlows),
          latest(lastSaleDate, second.lastSaleDate),
          open != null ? open : second.open,
          dayMove.plus(second.dayMove));
    }
  }

  record Bond(
      String family,
      String categoryCode,
      Set<UUID> instrumentIds,
      UUID primaryInstrumentId,
      BigDecimal grossValue,
      BigDecimal costBase,
      BigDecimal realizedProfit,
      Ledger.Dividends dividends,
      List<TaxPolicy.InterestPayout> coupons,
      List<CashFlow> positionFlows,
      LocalDateTime lastSaleDate,
      boolean rateUnavailable,
      List<OpenLot> openLots,
      DayMove dayMove) implements Holding {

    static Bond empty(String family, String categoryCode) {
      return new Bond(
          family,
          categoryCode,
          Set.of(),
          null,
          BigDecimal.ZERO,
          BigDecimal.ZERO,
          BigDecimal.ZERO,
          Ledger.Dividends.NONE,
          List.of(),
          List.of(),
          null,
          false,
          List.of(),
          DayMove.NONE);
    }

    @Override
    public String key() {
      return "BOND:" + family;
    }

    @Override
    public String name() {
      return family;
    }

    @Override
    public String symbol() {
      return family;
    }

    @Override
    public BigDecimal income() {
      BigDecimal total = BigDecimal.ZERO;
      for (TaxPolicy.InterestPayout payout : coupons) {
        total = total.add(payout.grossBase());
      }
      return total.add(dividends.amount());
    }

    @Override
    public BigDecimal incomeTax() {
      BigDecimal total = BigDecimal.ZERO;
      for (TaxPolicy.InterestPayout payout : coupons) {
        total = total.add(TaxPolicy.belka(payout.grossBase()));
      }
      return total.add(dividends.tax());
    }

    @Override
    public boolean degraded() {
      return rateUnavailable;
    }

    @Override
    public Bond withDividends(Ledger.Dividends additional) {
      return new Bond(
          family,
          categoryCode,
          instrumentIds,
          primaryInstrumentId,
          grossValue,
          costBase,
          realizedProfit,
          dividends.plus(additional),
          coupons,
          positionFlows,
          lastSaleDate,
          rateUnavailable,
          openLots,
          dayMove);
    }

    @Override
    public Bond merge(Holding other) {
      Bond second = (Bond) other;
      Set<UUID> mergedInstruments = new LinkedHashSet<>(instrumentIds);
      mergedInstruments.addAll(second.instrumentIds);
      return new Bond(
          family,
          categoryCode,
          mergedInstruments,
          primaryInstrumentId != null ? primaryInstrumentId : second.primaryInstrumentId,
          grossValue.add(second.grossValue),
          costBase.add(second.costBase),
          realizedProfit.add(second.realizedProfit),
          dividends.plus(second.dividends),
          Ledger.concat(coupons, second.coupons),
          Ledger.concat(positionFlows, second.positionFlows),
          latest(lastSaleDate, second.lastSaleDate),
          rateUnavailable || second.rateUnavailable,
          Ledger.concat(openLots, second.openLots),
          dayMove.plus(second.dayMove));
    }
  }

  private static LocalDateTime latest(LocalDateTime first, LocalDateTime second) {
    if (first == null) {
      return second;
    }
    return second != null && second.isAfter(first) ? second : first;
  }
}
