package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import pl.investassist.common.enums.Currency;
import pl.investassist.instrument.entity.Instrument;
import pl.investassist.instrument.enums.AssetCategory;
import pl.investassist.instrument.enums.InstrumentType;
import pl.investassist.marketdata.model.MarketQuote;
import pl.investassist.marketdata.model.PriceHistory;
import pl.investassist.portfolio.entity.Transaction;

final class HoldingValuer {

  record Context(MarketSnapshot market, String baseCurrency, LocalDate date, boolean taxApplies) {

    static Context of(ValuationInput input, LocalDate date) {
      return new Context(input.market(), input.baseCurrency(), date, input.appliesTax());
    }

    boolean isToday() {
      return date.equals(market.today());
    }
  }

  private record BondIdentity(String family, String categoryCode, UUID instrumentId, String symbol) {}

  private HoldingValuer() {}

  static Holding value(Ledger.PositionKey key, Position position, Ledger ledger, Context context) {
    UUID instrumentId = key.instrumentId();
    Instrument instrument = context.market().instruments().get(instrumentId);
    Transaction sample = ledger.firstTransactionOf(instrumentId);
    boolean bond = BondFamily.isBondPosition(
        instrument,
        key.seriesName(),
        position.hasBondMetadata() || BondFamily.hasBondMetadata(sample));
    String symbol = symbolOf(instrument, instrumentId);
    String name = nameOf(instrument, symbol);
    String categoryCode = categoryCode(instrument, key.seriesName(), position.hasBondMetadata());
    LocalDateTime lastSale = lastSale(position);

    if (bond) {
      BondIdentity identity =
          new BondIdentity(bondFamily(key, position, symbol), categoryCode, instrumentId, symbol);
      return valueBond(identity, instrument, position, lastSale, context);
    }
    Holding.OpenPosition open = position.currentQuantity().signum() > 0
        ? openPosition(instrumentId, instrument, position, context)
        : null;
    return new Holding.Equity(
        instrumentId,
        name,
        symbol,
        categoryCode,
        position.currentCostBase(),
        position.realizedProfitBase(),
        Ledger.Dividends.NONE,
        List.copyOf(position.cashFlows()),
        lastSale,
        open,
        equityDayMove(instrumentId, instrument, position, open, context));
  }

  static Holding dividendOnly(
      Ledger.DividendKey key, Ledger.Dividends dividends, Context context) {
    if (key.bondFamily() != null) {
      return Holding.Bond.empty(key.bondFamily(), AssetCategory.TREASURY_BONDS.name())
          .withDividends(dividends);
    }
    Instrument instrument = context.market().instruments().get(key.instrumentId());
    String symbol = symbolOf(instrument, key.instrumentId());
    return new Holding.Equity(
            key.instrumentId(),
            nameOf(instrument, symbol),
            symbol,
            categoryCode(instrument, null, false),
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            Ledger.Dividends.NONE,
            List.of(),
            null,
            null,
            DayMove.NONE)
        .withDividends(dividends);
  }

  static String categoryCode(Instrument instrument, String seriesName, boolean hasBondMetadata) {
    if (BondFamily.isBondPosition(instrument, seriesName, hasBondMetadata)) {
      return AssetCategory.TREASURY_BONDS.name();
    }
    if (instrument != null && instrument.getAssetCategory() != null) {
      return instrument.getAssetCategory().name();
    }
    return AssetCategory.OTHER.name();
  }

  private static String symbolOf(Instrument instrument, UUID instrumentId) {
    return instrument != null && instrument.getSymbol() != null
        ? instrument.getSymbol()
        : instrumentId.toString();
  }

  private static String nameOf(Instrument instrument, String symbol) {
    return instrument != null && instrument.getName() != null ? instrument.getName() : symbol;
  }

  private static String quoteCurrency(Instrument instrument, MarketQuote quote, PriceHistory history) {
    if (quote != null && !quote.unavailable() && quote.currency() != null && !quote.currency().isBlank()) {
      return Currency.normalizeCode(quote.currency(), null);
    }
    if (history != null && history.currency() != null && !history.currency().isBlank()) {
      return Currency.normalizeCode(history.currency(), null);
    }
    return instrument != null && instrument.getCurrency() != null
        ? instrument.getCurrency().name()
        : null;
  }

  private static BigDecimal equityUnitPrice(
      MarketQuote quote,
      PriceHistory history,
      LocalDate date,
      boolean isToday,
      BigDecimal fallbackPriceNative) {
    if (isToday && quote != null && !quote.unavailable() && quote.price() != null) {
      return quote.price();
    }
    if (history != null) {
      BigDecimal close = history.resolveCloseOnOrBefore(date, null);
      if (close != null) {
        return close;
      }
    }
    return fallbackPriceNative != null ? fallbackPriceNative : BigDecimal.ZERO;
  }

  private static String bondFamily(Ledger.PositionKey key, Position position, String symbol) {
    String series = key.seriesName() != null ? key.seriesName() : symbol;
    return BondFamily.resolve(series, position.lastTermMonths())
        .map(BondFamily::name)
        .orElse(series != null && !series.isBlank() ? series : "UNKNOWN");
  }

  private static LocalDateTime lastSale(Position position) {
    LocalDateTime lastSale = null;
    for (TaxPolicy.Disposal disposal : position.disposals()) {
      if (disposal.executedAt() != null && (lastSale == null || disposal.executedAt().isAfter(lastSale))) {
        lastSale = disposal.executedAt();
      }
    }
    return lastSale;
  }

  private static Holding.OpenPosition openPosition(
      UUID instrumentId, Instrument instrument, Position position, Context context) {
    String quoteKey = MarketSnapshot.quoteKey(instrument, instrumentId);
    boolean today = context.isToday();
    MarketQuote quote = today ? context.market().quotes().get(quoteKey) : null;
    PriceHistory history = context.market().histories().get(quoteKey);
    boolean priceMissing = today
        ? quote == null || quote.unavailable() || quote.price() == null
        : history == null || history.resolveCloseOnOrBefore(context.date(), null) == null;
    String quoteCurrency = quoteCurrency(instrument, quote, history);
    BigDecimal fxRate =
        context.market().requireFxRate(quoteCurrency, context.baseCurrency(), context.date(), today);
    BigDecimal unitPrice = equityUnitPrice(
        quote, history, context.date(), today, position.currentAvgBuyPriceNative());
    BigDecimal quantity = position.currentQuantity();
    InstrumentType type = instrument != null && instrument.getType() != null
        ? instrument.getType()
        : InstrumentType.STOCK;
    return new Holding.OpenPosition(
        instrumentId,
        type,
        quoteCurrency,
        priceMissing,
        !priceMissing && quote != null && quote.stale(),
        quantity,
        position.currentAvgBuyPriceNative(),
        unitPrice,
        fxRate,
        hasDailyReference(quote) ? priceChangePercent(quote) : BigDecimal.ZERO,
        position.activeLots());
  }

  private static boolean hasDailyReference(MarketQuote quote) {
    return quote != null
        && !quote.unavailable()
        && quote.price() != null
        && quote.previousClose() != null
        && quote.previousClose().signum() > 0;
  }

  private static BigDecimal priceChangePercent(MarketQuote quote) {
    return quote.price()
        .subtract(quote.previousClose())
        .multiply(Rounding.HUNDRED)
        .divide(quote.previousClose(), 2, RoundingMode.HALF_UP);
  }

  private static DayMove equityDayMove(
      UUID instrumentId,
      Instrument instrument,
      Position position,
      Holding.OpenPosition open,
      Context context) {
    if (!context.isToday()) {
      return DayMove.NONE;
    }
    MarketQuote quote =
        context.market().quotes().get(MarketSnapshot.quoteKey(instrument, instrumentId));
    if (!hasDailyReference(quote)) {
      return open == null
          ? DayMove.NONE
          : DayMove.unchanged(open.quantity().multiply(open.unitPriceNative()).multiply(open.fxRate()));
    }
    String quoteCurrency = quoteCurrency(instrument, quote, null);
    BigDecimal fxRate = open != null
        ? open.fxRate()
        : context.market().fxRate(quoteCurrency, context.baseCurrency(), context.date(), true);
    if (fxRate == null) {
      return DayMove.NONE;
    }
    LocalDate referenceDate = quote.previousCloseDate() != null
        ? quote.previousCloseDate()
        : context.date().minusDays(1);
    BigDecimal referenceFx =
        context.market().fxRate(quoteCurrency, context.baseCurrency(), referenceDate, false);
    BigDecimal unitValue = quote.price().multiply(fxRate);
    BigDecimal referenceUnitValue =
        quote.previousClose().multiply(referenceFx != null ? referenceFx : fxRate);

    DayMove move = DayMove.NONE;
    for (Position.Lot lot : position.allLots()) {
      move = move.plus(DayMove.of(lot, referenceDate, unitValue, referenceUnitValue));
    }
    return move;
  }

  /** Bonds accrue every calendar day, so they are always compared with yesterday. */
  private static DayMove bondDayMove(
      Position.Lot lot,
      String series,
      BondFamily.LotPricing pricing,
      String quoteCurrency,
      Context context) {
    LocalDate referenceDate = context.date().minusDays(1);
    if (lot.remainingQuantity().add(lot.soldQuantityAfter(referenceDate)).signum() <= 0) {
      return DayMove.NONE;
    }
    BigDecimal fxRate = context.market()
        .requireFxRate(quoteCurrency, context.baseCurrency(), context.date(), true);
    BigDecimal unitValue = BigDecimal.valueOf(pricing.unitPriceNative()).multiply(fxRate);
    BondFamily.LotPricing reference =
        BondFamily.priceLot(lot, series, referenceDate, context.market());
    if (pricing.rateUnavailable()
        || (reference.rateUnavailable() && !lot.boughtAfter(referenceDate))) {
      return DayMove.unchanged(lot.remainingQuantity().multiply(unitValue));
    }
    BigDecimal referenceFx =
        context.market().fxRate(quoteCurrency, context.baseCurrency(), referenceDate, false);
    BigDecimal referenceUnitValue = BigDecimal.valueOf(reference.unitPriceNative())
        .multiply(referenceFx != null ? referenceFx : fxRate);

    DayMove move = DayMove.of(lot, referenceDate, unitValue, referenceUnitValue);
    for (BondFamily.Coupon coupon : pricing.coupons()) {
      if (coupon.date().isAfter(referenceDate)) {
        BigDecimal couponFx = context.market()
            .requireFxRate(quoteCurrency, context.baseCurrency(), coupon.date(), false);
        move = move.plusIncome(couponBase(coupon, lot.quantityAt(coupon.date()), couponFx));
      }
    }
    return move;
  }

  private static Holding valueBond(
      BondIdentity identity,
      Instrument instrument,
      Position position,
      LocalDateTime lastSale,
      Context context) {
    String quoteCurrency = quoteCurrency(instrument, null, null);
    BigDecimal openFxRate = position.currentQuantity().signum() > 0
        ? context.market().requireFxRate(quoteCurrency, context.baseCurrency(), context.date(), context.isToday())
        : BigDecimal.ONE;
    BigDecimal grossValue = BigDecimal.ZERO;
    boolean rateUnavailable = false;
    List<TaxPolicy.InterestPayout> payouts = new ArrayList<>();
    List<Holding.OpenLot> openLots = new ArrayList<>();
    DayMove dayMove = DayMove.NONE;

    for (Position.Lot lot : position.allLots()) {
      if (lot.initialQuantity().signum() <= 0) {
        continue;
      }
      String series = lot.seriesName() != null ? lot.seriesName() : identity.symbol();
      BondFamily.LotPricing pricing = BondFamily.priceLot(lot, series, context.date(), context.market());
      List<Holding.CouponValue> lotCoupons =
          collectCoupons(lot, pricing, quoteCurrency, context, payouts);
      if (context.isToday()) {
        dayMove = dayMove.plus(bondDayMove(lot, series, pricing, quoteCurrency, context));
      }
      if (lot.remainingQuantity().signum() > 0) {
        BigDecimal valueBase = lot.remainingQuantity()
            .multiply(BigDecimal.valueOf(pricing.unitPriceNative()))
            .multiply(openFxRate);
        grossValue = grossValue.add(valueBase);
        rateUnavailable |= pricing.rateUnavailable();
        BigDecimal yieldPct = pricing.rateUnavailable()
            ? null
            : BigDecimal.valueOf(pricing.annualRatePct());
        openLots.add(new Holding.OpenLot(lot, valueBase, lot.remainingCostBase(), yieldPct, lotCoupons));
      }
    }
    return new Holding.Bond(
        identity.family(),
        identity.categoryCode(),
        Set.of(identity.instrumentId()),
        openLots.isEmpty() ? null : identity.instrumentId(),
        grossValue,
        position.currentCostBase(),
        position.realizedProfitBase(),
        Ledger.Dividends.NONE,
        payouts,
        List.copyOf(position.cashFlows()),
        lastSale,
        rateUnavailable,
        openLots,
        dayMove);
  }

  /** Adds taxable payouts for every coupon and returns the coupons still owed to the open quantity. */
  private static List<Holding.CouponValue> collectCoupons(
      Position.Lot lot,
      BondFamily.LotPricing pricing,
      String quoteCurrency,
      Context context,
      List<TaxPolicy.InterestPayout> payouts) {
    boolean open = lot.remainingQuantity().signum() > 0;
    List<Holding.CouponValue> openCoupons = new ArrayList<>();
    for (BondFamily.Coupon coupon : pricing.coupons()) {
      BigDecimal quantityAtCoupon = lot.quantityAt(coupon.date());
      if (quantityAtCoupon.signum() <= 0) {
        continue;
      }
      BigDecimal couponFx =
          context.market().requireFxRate(quoteCurrency, context.baseCurrency(), coupon.date(), false);
      payouts.add(new TaxPolicy.InterestPayout(
          coupon.date().atStartOfDay(), couponBase(coupon, quantityAtCoupon, couponFx), BigDecimal.ZERO));
      if (open) {
        openCoupons.add(new Holding.CouponValue(
            coupon.date(), couponBase(coupon, lot.remainingQuantity(), couponFx)));
      }
    }
    return openCoupons;
  }

  private static BigDecimal couponBase(
      BondFamily.Coupon coupon, BigDecimal quantity, BigDecimal couponFx) {
    return BigDecimal.valueOf(coupon.grossNative()).multiply(quantity).multiply(couponFx);
  }
}
