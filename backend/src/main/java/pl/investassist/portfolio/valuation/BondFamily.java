package pl.investassist.portfolio.valuation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import pl.investassist.instrument.entity.Instrument;
import pl.investassist.instrument.enums.InstrumentType;
import pl.investassist.portfolio.entity.Transaction;

public enum BondFamily {
  OTS(3, 3, Payout.AT_MATURITY, RateType.FIXED),
  ROR(12, 1, Payout.COUPON, RateType.NBP_REF),
  DOR(24, 1, Payout.COUPON, RateType.NBP_REF),
  TOS(36, 12, Payout.AT_MATURITY, RateType.FIXED),
  COI(48, 12, Payout.COUPON, RateType.CPI),
  ROS(72, 12, Payout.AT_MATURITY, RateType.CPI),
  EDO(120, 12, Payout.AT_MATURITY, RateType.CPI),
  ROD(144, 12, Payout.AT_MATURITY, RateType.CPI);

  public enum RateType {
    FIXED,
    CPI,
    NBP_REF
  }

  /** AT_MATURITY capitalizes interest into the principal; COUPON pays it out each period. */
  public enum Payout {
    AT_MATURITY,
    COUPON
  }

  record Coupon(LocalDate date, double grossNative) {}

  record LotPricing(
      double unitPriceNative, double annualRatePct, boolean rateUnavailable, List<Coupon> coupons) {}

  private record PeriodRate(double ratePct, boolean unavailable) {}

  private static final String GENERIC_SYMBOL = "PL_BOND";
  private static final String SERIES_PREFIX = GENERIC_SYMBOL + "_";
  static final double NOMINAL_PRICE = 100.0;
  private static final int CPI_LAG_MONTHS = 2;

  private final int termMonths;
  private final int periodMonths;
  private final Payout payout;
  private final RateType rateType;

  BondFamily(int termMonths, int periodMonths, Payout payout, RateType rateType) {
    this.termMonths = termMonths;
    this.periodMonths = periodMonths;
    this.payout = payout;
    this.rateType = rateType;
  }

  public int termMonths() {
    return termMonths;
  }

  public RateType rateType() {
    return rateType;
  }

  public Payout payout() {
    return payout;
  }

  public boolean isInflationIndexed() {
    return rateType == RateType.CPI;
  }

  public static String normalizeSeries(String seriesName) {
    return seriesName != null && !seriesName.trim().isBlank()
        ? seriesName.trim().toUpperCase(Locale.ROOT)
        : null;
  }

  /** Single bond predicate shared by transaction validation and valuation. */
  public static boolean isBond(
      InstrumentType type, String symbol, String seriesName, boolean hasBondMetadata) {
    if (type == InstrumentType.ETF || type == InstrumentType.STOCK) {
      return false;
    }
    return hasBondMetadata
        || type == InstrumentType.BOND
        || find(seriesName).isPresent()
        || isBondSymbol(symbol);
  }

  public static boolean isBondPosition(
      Instrument instrument, String seriesName, boolean hasBondMetadata) {
    return isBond(
        instrument != null ? instrument.getType() : null,
        instrument != null ? instrument.getSymbol() : null,
        seriesName,
        hasBondMetadata);
  }

  private static boolean isBondSymbol(String symbol) {
    if (symbol == null) {
      return false;
    }
    String upper = symbol.trim().toUpperCase(Locale.ROOT);
    return upper.equals(GENERIC_SYMBOL) || find(upper).isPresent();
  }

  public static boolean isBondTransaction(Transaction transaction, Instrument instrument) {
    return isBondPosition(
        instrument,
        transaction != null ? transaction.getSeriesName() : null,
        hasBondMetadata(transaction));
  }

  public static boolean hasBondMetadata(Transaction transaction) {
    return transaction != null
        && (transaction.getBondRate() != null
            || transaction.getBondMargin() != null
            || transaction.getTermMonths() != null
            || find(transaction.getSeriesName()).isPresent());
  }

  public static Optional<BondFamily> find(String seriesOrSymbol) {
    if (seriesOrSymbol == null || seriesOrSymbol.isBlank()) {
      return Optional.empty();
    }
    String upper = seriesOrSymbol.trim().toUpperCase(Locale.ROOT);
    if (upper.startsWith(SERIES_PREFIX)) {
      upper = upper.substring(SERIES_PREFIX.length());
    }
    for (BondFamily family : values()) {
      String code = family.name();
      boolean datedSeries = upper.length() == code.length() + 4
          && upper.startsWith(code)
          && upper.substring(code.length()).chars().allMatch(Character::isDigit);
      if (upper.equals(code) || datedSeries) {
        return Optional.of(family);
      }
    }
    return Optional.empty();
  }

  /** Family from the series prefix, or from the term when the series is missing or generic. */
  public static Optional<BondFamily> resolve(String seriesOrSymbol, Integer termMonths) {
    Optional<BondFamily> byPrefix = find(seriesOrSymbol);
    if (byPrefix.isPresent()) {
      return byPrefix;
    }
    boolean namedSeries = seriesOrSymbol != null
        && !seriesOrSymbol.isBlank()
        && !GENERIC_SYMBOL.equalsIgnoreCase(seriesOrSymbol.trim());
    if (namedSeries || termMonths == null) {
      return Optional.empty();
    }
    for (BondFamily family : values()) {
      if (family.termMonths == termMonths) {
        return Optional.of(family);
      }
    }
    return Optional.empty();
  }

  static LotPricing priceLot(
      Position.Lot lot, String seriesName, LocalDate date, MarketSnapshot market) {
    if (lot.executedAt() == null || date == null) {
      return new LotPricing(NOMINAL_PRICE, 0.0, false, List.of());
    }
    Optional<BondFamily> family = resolve(seriesName, lot.termMonths());
    if (family.isEmpty()) {
      return new LotPricing(NOMINAL_PRICE, 0.0, true, List.of());
    }
    LocalDate startDay = lot.executedAt().toLocalDate();
    if (!date.isAfter(startDay)) {
      return new LotPricing(NOMINAL_PRICE, initialRatePct(lot), lot.bondRate() == null, List.of());
    }
    return family.get().accrue(lot, startDay, date, market);
  }

  private LotPricing accrue(
      Position.Lot lot, LocalDate startDay, LocalDate date, MarketSnapshot market) {
    double principal = NOMINAL_PRICE;
    double carryingValue = NOMINAL_PRICE;
    double currentRatePct = initialRatePct(lot);
    boolean rateUnavailable = false;
    List<Coupon> coupons = new ArrayList<>();

    for (int period = 1; period <= termMonths / periodMonths; period++) {
      LocalDate periodStart = startDay.plusMonths((long) (period - 1) * periodMonths);
      LocalDate periodEnd = startDay.plusMonths((long) period * periodMonths);
      if (date.isBefore(periodStart)) {
        carryingValue = principal;
        break;
      }
      PeriodRate periodRate = periodRate(period, periodStart, lot, market);
      if (date.equals(periodStart)) {
        if (!periodRate.unavailable()) {
          currentRatePct = periodRate.ratePct();
        }
        carryingValue = principal;
        break;
      }
      rateUnavailable |= periodRate.unavailable();
      currentRatePct = periodRate.ratePct();

      double fullPeriodInterest = periodInterest(principal, periodRate.ratePct(), periodStart, periodEnd);
      if (!date.isBefore(periodEnd)) {
        if (payout == Payout.AT_MATURITY) {
          principal += fullPeriodInterest;
        } else {
          coupons.add(new Coupon(periodEnd, fullPeriodInterest));
        }
        carryingValue = principal;
      } else {
        long elapsedDays = Math.max(0L, ChronoUnit.DAYS.between(periodStart, date));
        double periodDays = daysInPeriod(periodStart, periodEnd);
        carryingValue = principal + fullPeriodInterest * (elapsedDays / periodDays);
        break;
      }
    }
    return new LotPricing(carryingValue, currentRatePct, rateUnavailable, coupons);
  }

  private static double initialRatePct(Position.Lot lot) {
    return lot.bondRate() != null ? Math.max(0.0, lot.bondRate().doubleValue()) : 0.0;
  }

  private PeriodRate periodRate(
      int period, LocalDate periodStart, Position.Lot lot, MarketSnapshot market) {
    if (period == 1 || rateType == RateType.FIXED) {
      return lot.bondRate() == null
          ? new PeriodRate(0.0, true)
          : new PeriodRate(Math.max(0.0, lot.bondRate().doubleValue()), false);
    }
    if (rateType == RateType.CPI) {
      LocalDate lagDate = periodStart.minusMonths(CPI_LAG_MONTHS);
      BigDecimal cpi = market.monthlyCpi(lagDate.getYear(), lagDate.getMonthValue());
      if (cpi == null) {
        return new PeriodRate(0.0, true);
      }
      double margin = lot.bondMargin() != null ? Math.max(0.0, lot.bondMargin().doubleValue()) : 0.0;
      return new PeriodRate(Math.max(0.0, cpi.doubleValue()) + margin, false);
    }
    BigDecimal reference = market.nbpRateOnOrBefore(periodStart);
    if (reference == null) {
      return new PeriodRate(0.0, true);
    }
    double margin = lot.bondMargin() != null ? lot.bondMargin().doubleValue() : 0.0;
    return new PeriodRate(Math.max(0.0, reference.doubleValue() + margin), false);
  }

  private double periodInterest(
      double principal, double ratePct, LocalDate periodStart, LocalDate periodEnd) {
    if (periodMonths == 1) {
      return principal * (ratePct / 100.0) * (daysInPeriod(periodStart, periodEnd) / 365.0);
    }
    return principal * (ratePct / 100.0) * (periodMonths / 12.0);
  }

  private static double daysInPeriod(LocalDate periodStart, LocalDate periodEnd) {
    return Math.max(1L, ChronoUnit.DAYS.between(periodStart, periodEnd));
  }
}
