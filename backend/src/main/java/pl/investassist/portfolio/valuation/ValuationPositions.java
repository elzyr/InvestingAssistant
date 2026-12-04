package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import pl.investassist.instrument.enums.AssetCategory;
import pl.investassist.instrument.enums.InstrumentType;
import pl.investassist.portfolio.dto.response.PortfolioValuationResponse.FxDecompositionDto;
import pl.investassist.portfolio.dto.response.PortfolioValuationResponse.ValuationPositionDto;
import pl.investassist.portfolio.dto.response.PortfolioValuationResponse.ValuationSubPositionDto;
import pl.investassist.portfolio.dto.response.SubPositionsType;

final class ValuationPositions {

  private static final Logger log = LoggerFactory.getLogger(ValuationPositions.class);
  private static final int FX_SCALE = 8;

  record FxSplit(double marketReturnPct, double fxReturnPct) {}

  private record SubPositionKey(String seriesName, LocalDate purchaseDate) {}

  private ValuationPositions() {}

  static FxSplit fxDecomposition(double buyPrice, double currentPrice, double buyFx, double currentFx) {
    if (!Double.isFinite(buyPrice)
        || !Double.isFinite(currentPrice)
        || !Double.isFinite(buyFx)
        || !Double.isFinite(currentFx)
        || buyPrice <= 0.0
        || buyFx <= 0.0
        || currentPrice < 0.0
        || currentFx < 0.0) {
      return null;
    }
    return new FxSplit(
        ((currentPrice - buyPrice) / buyPrice) * 100.0, ((currentFx - buyFx) / buyFx) * 100.0);
  }



  static List<ValuationPositionDto> map(PortfolioSnapshot snapshot, HoldingValuer.Context context) {
    BigDecimal grossTotal = snapshot.grossTotalValue();
    List<ValuationPositionDto> positions = new ArrayList<>();
    for (Holding holding : snapshot.holdings()) {
      TaxPolicy.PositionTax tax = snapshot.taxOf(holding);
      if (holding instanceof Holding.Equity equity && equity.open() != null) {
        positions.add(equityPosition(equity, tax, context, grossTotal));
      } else if (holding instanceof Holding.Bond bond && !bond.openLots().isEmpty()) {
        positions.add(bondPosition(bond, tax, context, grossTotal));
      }
    }
    positions.sort(Comparator.comparing(ValuationPositionDto::valueBase).reversed());
    return List.copyOf(positions);
  }

  static BigDecimal share(BigDecimal value, BigDecimal total) {
    if (total == null || total.signum() <= 0 || value == null) {
      return BigDecimal.ZERO;
    }
    return value.multiply(Rounding.HUNDRED).divide(total, 2, RoundingMode.HALF_UP);
  }

  private static FxDecompositionDto fxDecomposition(
      String quoteCurrency,
      String baseCurrency,
      BigDecimal buyPrice,
      BigDecimal currentPrice,
      BigDecimal buyFx,
      BigDecimal currentFx) {
    if (quoteCurrency == null || quoteCurrency.equalsIgnoreCase(baseCurrency)) {
      return null;
    }
    FxSplit decomposition = fxDecomposition(
        buyPrice.doubleValue(), currentPrice.doubleValue(), buyFx.doubleValue(), currentFx.doubleValue());
    if (decomposition == null) {
      return null;
    }
    return new FxDecompositionDto(
        quoteCurrency,
        baseCurrency,
        Rounding.fromDouble(decomposition.marketReturnPct(), 2),
        Rounding.fromDouble(decomposition.fxReturnPct(), 2));
  }

  private static ValuationPositionDto equityPosition(
      Holding.Equity holding,
      TaxPolicy.PositionTax tax,
      HoldingValuer.Context context,
      BigDecimal grossTotal) {
    Holding.OpenPosition open = holding.open();
    BigDecimal value = Rounding.scale(holding.grossValue(), 2);
    BigDecimal totalCostNative = BigDecimal.ZERO;
    for (Position.Lot lot : open.activeLots()) {
      totalCostNative = totalCostNative.add(lot.remainingCostNative());
    }
    BigDecimal averageBuyFx = totalCostNative.signum() > 0
        ? holding.costBase().divide(totalCostNative, FX_SCALE, RoundingMode.HALF_UP)
        : open.fxRate();
    FxDecompositionDto decomposition = fxDecomposition(
        open.quoteCurrency(),
        context.baseCurrency(),
        open.averageBuyPriceNative(),
        open.unitPriceNative(),
        averageBuyFx,
        open.fxRate());
    Double xirr = holding.xirr(tax, context.taxApplies(), context.market().now());
    return new ValuationPositionDto(
        open.instrumentId().toString(),
        open.instrumentId(),
        holding.symbol(),
        holding.name(),
        open.type().name(),
        holding.categoryCode(),
        open.quoteCurrency(),
        Rounding.scale(open.quantity(), 6),
        Rounding.scale(open.unitPriceNative(), 4),
        value,
        Rounding.scale(holding.costBase(), 2),
        Rounding.scale(tax.netProfit(), 2),
        Rounding.percent(tax.netProfit(), holding.costBase()),
        open.dailyChangePercent(),
        share(value, grossTotal),
        Rounding.ratioToPercent(xirr),
        null,
        null,
        null,
        null,
        null,
        open.priceUnavailable(),
        open.priceStale(),
        false,
        SubPositionsType.PURCHASES,
        decomposition,
        equitySubPositions(holding, open, context, grossTotal));
  }

  private static List<ValuationSubPositionDto> equitySubPositions(
      Holding.Equity holding,
      Holding.OpenPosition open,
      HoldingValuer.Context context,
      BigDecimal grossTotal) {
    List<ValuationSubPositionDto> subPositions = new ArrayList<>(open.activeLots().size());
    for (Position.Lot lot : open.activeLots()) {
      BigDecimal lotValue = lot.remainingQuantity().multiply(open.unitPriceNative()).multiply(open.fxRate());
      BigDecimal lotCost = lot.remainingCostBase();
      BigDecimal lotGrossProfit = lotValue.subtract(lotCost);
      BigDecimal lotTax = TaxPolicy.belka(lotGrossProfit, context.taxApplies());
      BigDecimal lotProfit = lotGrossProfit.subtract(lotTax);
      BigDecimal lotNetValue = lotValue.subtract(lotTax).max(BigDecimal.ZERO);
      Double lotXirr = Xirr.forHolding(
          List.of(new CashFlow(-lotCost.doubleValue(), lot.executedAt())),
          lotNetValue.doubleValue(),
          context.market().now());
      BigDecimal lotBuyFx = lot.initialCostNative().signum() > 0
          ? lot.initialCostBase().divide(lot.initialCostNative(), FX_SCALE, RoundingMode.HALF_UP)
          : open.fxRate();
      FxDecompositionDto lotDecomposition = fxDecomposition(
          open.quoteCurrency(),
          context.baseCurrency(),
          lot.nativeBuyPrice(),
          open.unitPriceNative(),
          lotBuyFx,
          open.fxRate());
      subPositions.add(new ValuationSubPositionDto(
          lot.transactionId() != null ? lot.transactionId().toString() : holding.symbol() + "-" + lot.executedAt(),
          lot.transactionId(),
          lot.executedAt() != null ? lot.executedAt().toLocalDate().toString() : "",
          lot.executedAt() != null ? lot.executedAt().toLocalDate() : null,
          Rounding.scale(lot.remainingQuantity(), 6),
          Rounding.scale(lot.transactionPrice(), 4),
          lot.transactionCurrency() != null ? lot.transactionCurrency().name() : open.quoteCurrency(),
          share(Rounding.scale(lotValue, 2), grossTotal),
          Rounding.scale(lotCost, 2),
          Rounding.scale(lotValue, 2),
          Rounding.scale(lotProfit, 2),
          Rounding.percent(lotProfit, lotCost),
          Rounding.ratioToPercent(lotXirr),
          Rounding.scale(open.unitPriceNative(), 4),
          null,
          null,
          lotDecomposition));
    }
    return subPositions;
  }

  private static ValuationPositionDto bondPosition(
      Holding.Bond holding,
      TaxPolicy.PositionTax tax,
      HoldingValuer.Context context,
      BigDecimal grossTotal) {
    String family = holding.symbol();
    BigDecimal quantity = BigDecimal.ZERO;
    BigDecimal minRate = null;
    BigDecimal maxRate = null;
    BigDecimal latestMargin = null;
    for (Holding.OpenLot entry : holding.openLots()) {
      Position.Lot lot = entry.lot();
      quantity = quantity.add(lot.remainingQuantity());
      if (lot.bondRate() != null) {
        minRate = minRate == null ? lot.bondRate() : minRate.min(lot.bondRate());
        maxRate = maxRate == null ? lot.bondRate() : maxRate.max(lot.bondRate());
      }
      if (lot.bondMargin() != null) {
        latestMargin = lot.bondMargin();
      }
    }
    BigDecimal averagePrice = unitPrice(holding.grossValue(), quantity);
    List<ValuationSubPositionDto> subPositions = subPositions(holding, context, grossTotal);
    if (holding.rateUnavailable()) {
      log.warn("Missing rate/CPI/NBP reference rate for bond family={}; valuation degraded", family);
    }
    BigDecimal value = Rounding.scale(holding.grossValue(), 2);
    return new ValuationPositionDto(
        "bond-" + family,
        holding.primaryInstrumentId(),
        family,
        family,
        InstrumentType.BOND.name(),
        AssetCategory.TREASURY_BONDS.name(),
        context.baseCurrency(),
        Rounding.scale(quantity, 4),
        Rounding.scale(averagePrice, 4),
        value,
        Rounding.scale(holding.costBase(), 2),
        Rounding.scale(tax.netProfit(), 2),
        Rounding.percent(tax.netProfit(), holding.costBase()),
        BigDecimal.ZERO,
        share(value, grossTotal),
        Rounding.ratioToPercent(holding.xirr(tax, context.taxApplies(), context.market().now())),
        family,
        maxRate,
        minRate,
        maxRate,
        latestMargin,
        holding.rateUnavailable(),
        false,
        holding.rateUnavailable(),
        SubPositionsType.BONDS_YEARLY,
        null,
        subPositions);
  }

  private static List<ValuationSubPositionDto> subPositions(
      Holding.Bond holding, HoldingValuer.Context context, BigDecimal grossTotal) {
    Map<SubPositionKey, List<Holding.OpenLot>> lotsBySubPosition = new LinkedHashMap<>();
    for (Holding.OpenLot entry : holding.openLots()) {
      Position.Lot lot = entry.lot();
      String series =
          lot.seriesName() != null && !lot.seriesName().isBlank() ? lot.seriesName() : holding.symbol();
      LocalDate purchaseDate =
          lot.executedAt() != null ? lot.executedAt().toLocalDate() : context.date();
      lotsBySubPosition
          .computeIfAbsent(new SubPositionKey(series, purchaseDate), ignored -> new ArrayList<>())
          .add(entry);
    }
    return lotsBySubPosition.keySet().stream()
        .sorted(Comparator.comparing(SubPositionKey::purchaseDate).reversed()
            .thenComparing(SubPositionKey::seriesName))
        .map(key -> subPosition(holding.symbol(), key, lotsBySubPosition.get(key), context, grossTotal))
        .toList();
  }

  private static ValuationSubPositionDto subPosition(
      String family,
      SubPositionKey key,
      List<Holding.OpenLot> entries,
      HoldingValuer.Context context,
      BigDecimal grossTotal) {
    BigDecimal quantity = BigDecimal.ZERO;
    BigDecimal value = BigDecimal.ZERO;
    BigDecimal cost = BigDecimal.ZERO;
    BigDecimal coupons = BigDecimal.ZERO;
    BigDecimal rate = null;
    BigDecimal margin = null;
    List<CashFlow> flows = new ArrayList<>();
    for (Holding.OpenLot entry : entries) {
      Position.Lot lot = entry.lot();
      quantity = quantity.add(lot.remainingQuantity());
      value = value.add(entry.valueBase());
      cost = cost.add(entry.costBase());
      if (lot.bondRate() != null) {
        rate = lot.bondRate();
      }
      if (lot.bondMargin() != null) {
        margin = lot.bondMargin();
      }
      if (lot.executedAt() != null) {
        flows.add(new CashFlow(-entry.costBase().doubleValue(), lot.executedAt()));
      }
      for (Holding.CouponValue coupon : entry.coupons()) {
        coupons = coupons.add(coupon.grossBase());
        BigDecimal netCoupon =
            coupon.grossBase().subtract(TaxPolicy.belka(coupon.grossBase(), context.taxApplies()));
        flows.add(new CashFlow(netCoupon.doubleValue(), coupon.date().atStartOfDay()));
      }
    }
    TaxPolicy.PositionTax tax =
        TaxPolicy.positionTax(value, cost, BigDecimal.ZERO, coupons, null, context.taxApplies());
    BigDecimal unitPrice = unitPrice(value, quantity);
    BigDecimal averageBuyPrice = unitPrice(cost, quantity);
    UUID transactionId = entries.size() == 1 ? entries.getFirst().lot().transactionId() : null;
    Double xirr = Xirr.forHolding(flows, tax.netValue().doubleValue(), context.market().now());
    return new ValuationSubPositionDto(
        family + "-" + key.seriesName() + "-" + key.purchaseDate(),
        transactionId,
        key.seriesName(),
        key.purchaseDate(),
        Rounding.scale(quantity, 4),
        Rounding.scale(averageBuyPrice, 4),
        context.baseCurrency(),
        share(Rounding.scale(value, 2), grossTotal),
        Rounding.scale(cost, 2),
        Rounding.scale(value, 2),
        Rounding.scale(tax.netProfit(), 2),
        Rounding.percent(tax.netProfit(), cost),
        Rounding.ratioToPercent(xirr),
        unitPrice,
        rate,
        margin,
        null);
  }

  private static BigDecimal unitPrice(BigDecimal total, BigDecimal quantity) {
    return quantity.signum() > 0
        ? total.divide(quantity, 4, RoundingMode.HALF_UP)
        : Rounding.fromDouble(BondFamily.NOMINAL_PRICE, 0);
  }
}
