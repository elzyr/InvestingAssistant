import type { TFunction } from 'i18next';
import type {
  ChartPoint,
  PortfolioSummary,
  Position,
  ProfitContributor,
  SubPosition,
  TimeframeOption,
} from '../types/dashboard.ts';
import type {
  AnnualSummaryData,
  MonthlyCategoryBreakdown,
  MonthlyReportRecord,
} from '../types/reports.types.ts';
import type {
  AnnualReportResponse,
  PortfolioTimelineResponse,
  PortfolioValuationResponse,
  ValuationPositionDto,
} from '../types/valuation.types.ts';
import { formatMoney, formatNumber, formatSignedFixedPercent, normalizeZero, toLocale } from './format.ts';
import { BOND_FAMILY_CODES } from './domain/assets.ts';
import type { BondFamilyResponse } from '../types/instrument.ts';
import { formatUtcDate, getShortMonthName, parseUtcNoonMs } from './domain/dates.ts';

const CATEGORY_COLORS: Record<string, string> = {
  TREASURY_BONDS: '#f59e0b',
  SP500: '#10b981',
  ETF_ALL_WORLD: '#38bdf8',
  ETF_WORLD: '#06b6d4',
  EMERGING_MARKETS: '#fb923c',
  PL_STOCKS: '#e11d48',
  US_STOCKS: '#2dd4bf',
  OTHER: '#94a3b8',
};

const CATEGORY_LABELS: Record<string, { key?: string; literal?: string }> = {
  TREASURY_BONDS: { key: 'reports.catTreasuryBonds' },
  SP500: { literal: 'S&P 500' },
  ETF_ALL_WORLD: { literal: 'ETF All-World' },
  ETF_WORLD: { literal: 'ETF World' },
  EMERGING_MARKETS: { key: 'reports.catEmerging' },
  PL_STOCKS: { key: 'reports.catPlStocks' },
  US_STOCKS: { key: 'reports.catUsStocks' },
};

function resolveBondFamilyName(family: string, t: TFunction): string {
  const code = family.toUpperCase();
  return (BOND_FAMILY_CODES as readonly string[]).includes(code)
    ? t(`dashboard.bondName.${code}`)
    : t('dashboard.bondsFamily', { family });
}

function resolveBondDescription(
  pos: ValuationPositionDto,
  families: readonly BondFamilyResponse[],
  t: TFunction
): string {
  const family = (pos.bondFamily || pos.symbol).toUpperCase();
  const rateType = families.find((f) => f.family === family)?.rateType;
  if (rateType === 'CPI') {
    return t(family === 'EDO' ? 'dashboard.antiInflation' : 'dashboard.inflationIndexed');
  }
  if (rateType === 'NBP_REF') return t('dashboard.variableRate');
  if (pos.bondRateMin != null && pos.bondRateMax != null) {
    if (pos.bondRateMin === pos.bondRateMax) {
      return t('dashboard.fixedRateLabel', { rate: pos.bondRateMin.toFixed(2) });
    }
    return t('dashboard.fixedRateRange', {
      min: pos.bondRateMin.toFixed(2),
      max: pos.bondRateMax.toFixed(2),
    });
  }
  return t(rateType === 'FIXED' ? 'dashboard.fixedRate' : 'dashboard.inflationIndexed');
}

function formatCategoryName(categoryCode: string, t: TFunction): string {
  const label = CATEGORY_LABELS[categoryCode];
  if (label?.literal) return label.literal;
  return t(label?.key ?? 'reports.catOther');
}

function toDecimalFraction(pct: number | null | undefined): number | null {
  return pct != null ? pct / 100 : null;
}

function mapFxDecomposition(
  fx: { marketReturnPct: number; fxReturnPct: number } | null | undefined
): { marketReturnPct: number; fxReturnPct: number } | null {
  return fx ? { marketReturnPct: fx.marketReturnPct, fxReturnPct: fx.fxReturnPct } : null;
}

function formatUnitPrice(price: number, currency: string, locale: string): string {
  return `${formatNumber(price, locale, { minimumFractionDigits: 2, maximumFractionDigits: 2 })} ${currency}`;
}

export function formatValuationSummary(
  resp: PortfolioValuationResponse | null | undefined,
  t: TFunction,
  language = 'en-US'
): PortfolioSummary {
  const locale = toLocale(language);
  const currency = resp?.baseCurrency || 'PLN';
  const taxMode = resp?.taxMode || 'NETTO';
  const shouldApplyTax = taxMode === 'NETTO';

  if (!resp) {
    return {
      portfolioValueFormatted: formatMoney(0, currency),
      dailyChange: 0,
      dailyChangeAmountFormatted: formatMoney(0, currency, true),
      dailyChangePercentFormatted: `${formatSignedFixedPercent(0, 2, true, locale)} ${t('dashboard.today')}`,
      totalCostFormatted: formatMoney(0, currency),
      totalProfitAmountFormatted: formatMoney(0, currency, true),
      totalProfitPercentFormatted: `${formatSignedFixedPercent(0, 1, true, locale)} ${t('dashboard.afterTax')}`,
      realProfitAmountFormatted: '—',
      realProfitPercentFormatted: '—',
      positionCount: 0,
      taxMode,
      profitLabel: t('dashboard.netProfit'),
      portfolioValueLabel: t('dashboard.netPortfolioValue'),
    };
  }

  const s = resp.summary;
  const annualizedUnit = t('dashboard.annualizedReturn');
  const aboveCpiUnit = t('dashboard.aboveCpi');
  const taxNoteSuffix = shouldApplyTax ? t('dashboard.afterTax') : t('dashboard.return');

  const totalProfitPctStr = formatSignedFixedPercent(s.netProfitPct, 1, true, locale);
  const totalProfitPercentFormatted =
    s.xirrPct != null
      ? `${totalProfitPctStr} · ${formatSignedFixedPercent(s.xirrPct, 1, false, locale)} ${annualizedUnit}`
      : `${totalProfitPctStr} ${taxNoteSuffix}`;

  let realProfitAmountFormatted = '—';
  let realProfitPercentFormatted = '—';
  if (s.realProfitAmount != null && s.realReturnPct != null) {
    const realPctStr = formatSignedFixedPercent(s.realReturnPct, 1, true, locale);
    realProfitAmountFormatted = formatMoney(s.realProfitAmount, currency, true);
    realProfitPercentFormatted =
      s.realXirrPct != null
        ? `${realPctStr} ${aboveCpiUnit} · ${formatSignedFixedPercent(s.realXirrPct, 1, false, locale)} ${annualizedUnit}`
        : `${realPctStr} ${aboveCpiUnit}`;
  }

  const taxNoteFormatted =
    shouldApplyTax && normalizeZero(Math.round(s.taxPaid)) > 0
      ? t('dashboard.belkaTaxNote', { amount: formatMoney(s.taxPaid, currency) })
      : undefined;

  return {
    portfolioValueFormatted: formatMoney(s.totalValue, currency),
    dailyChange: normalizeZero(s.dailyChange),
    dailyChangeAmountFormatted: formatMoney(s.dailyChange, currency, true),
    dailyChangePercentFormatted: `${formatSignedFixedPercent(s.dailyChangePct, 2, true, locale)} ${t('dashboard.today')}`,
    totalCostFormatted: formatMoney(s.totalInvested, currency),
    totalProfitAmountFormatted: formatMoney(s.netProfit, currency, true),
    totalProfitPercentFormatted,
    realProfitAmountFormatted,
    realProfitPercentFormatted,
    positionCount: s.positionsCount,
    taxMode,
    profitLabel: shouldApplyTax ? t('dashboard.netProfit') : t('dashboard.grossProfit'),
    portfolioValueLabel: shouldApplyTax
      ? t('dashboard.netPortfolioValue')
      : t('dashboard.grossPortfolioValue'),
    taxNoteFormatted,
  };
}

export function formatValuationPositions(
  resp: PortfolioValuationResponse | null | undefined,
  t: TFunction,
  language: string,
  bondFamilies: readonly BondFamilyResponse[] = []
): Position[] {
  if (!resp) return [];
  const locale = toLocale(language);
  const baseCurrency = resp.baseCurrency || 'PLN';
  const units = t('common.units');
  const atPrice = t('common.atPrice');

  return resp.positions.map((pos) => {
    const isBond = pos.category === 'BOND';
    const subPositions: SubPosition[] = pos.subPositions.map((sub) => {
      const commonSub: Omit<SubPosition, 'name' | 'subName' | 'sharePercent' | 'priceFormatted' | 'fxDecomposition'> = {
        id: sub.id,
        valueFormatted: formatMoney(sub.valueBase, baseCurrency),
        profitFormatted: formatMoney(sub.profitBase, baseCurrency, true),
        profitPercentFormatted: formatSignedFixedPercent(sub.profitPct, 1, true, locale),
        isProfit: sub.profitBase >= 0,
        transactionId: sub.transactionId || undefined,
        xirr: toDecimalFraction(sub.xirrPct),
      };
      if (isBond) {
        return {
          ...commonSub,
          name: `${t('dashboard.vintage')} ${sub.label}`,
          subName: `${formatNumber(sub.quantity, locale)} ${units} (${t('common.costBasis')} ${formatNumber(sub.investedBase, locale, { maximumFractionDigits: 0 })} ${baseCurrency})`,
          sharePercent: sub.sharePercent,
          shareNote: t('dashboard.ofPortfolio'),
          priceFormatted: formatUnitPrice(sub.currentPriceNative, baseCurrency, locale),
          fxDecomposition: null,
        };
      }

      const unitQuoteCurrency = pos.quoteCurrency || sub.txCurrency;
      return {
        ...commonSub,
        name: sub.date ? formatUtcDate(sub.date, locale) : sub.label,
        subName: `${formatNumber(sub.quantity, locale, { maximumFractionDigits: 8 })} ${units} ${atPrice} ${formatUnitPrice(sub.txPrice, sub.txCurrency, locale)}`,
        sharePercent: 0,
        priceFormatted: formatUnitPrice(sub.currentPriceNative ?? sub.txPrice, unitQuoteCurrency, locale),
        fxDecomposition: mapFxDecomposition(sub.fxDecomposition),
      };
    });

    const profitPercentStr = formatSignedFixedPercent(pos.profitPct, 1, true, locale);
    const commonPos = {
      id: pos.id,
      quantityFormatted: `${formatNumber(pos.quantity, locale)} ${units}`,
      sharePercent: pos.allocationPct,
      valueBase: pos.valueBase,
      profitBase: pos.profitBase,
      profitPct: pos.profitPct,
      valueFormatted: formatMoney(pos.valueBase, baseCurrency),
      profitFormatted: formatMoney(pos.profitBase, baseCurrency, true),
      isProfit: pos.profitBase >= 0,
      subPositions,
      xirr: toDecimalFraction(pos.xirrPct),
      isCpiUnavailable: pos.isCpiUnavailable,
    };

    if (isBond) {
      return {
        ...commonPos,
        ticker: resolveBondFamilyName(pos.bondFamily || pos.symbol, t),
        name: resolveBondDescription(pos, bondFamilies, t),
        type: 'BOND',
        priceFormatted: formatUnitPrice(pos.currentPriceNative, baseCurrency, locale),
        profitPercentFormatted: `${profitPercentStr} (${t('dashboard.interestAccrued')})`,
        subPositionsType: 'bonds_yearly',
        fxDecomposition: null,
      };
    }

    return {
      ...commonPos,
      ticker: pos.symbol,
      name: pos.name,
      type: pos.category,
      priceFormatted: formatUnitPrice(pos.currentPriceNative, pos.quoteCurrency, locale),
      profitPercentFormatted: profitPercentStr,
      subPositionsType: 'purchases',
      fxDecomposition: mapFxDecomposition(pos.fxDecomposition),
      isPriceUnavailable: pos.isPriceUnavailable,
      isPriceStale: pos.isPriceStale,
    };
  });
}

function minusUtcMonths(date: Date, months: number): Date {
  const target = new Date(Date.UTC(date.getUTCFullYear(), date.getUTCMonth() - months, 1));
  const lastDay = new Date(Date.UTC(target.getUTCFullYear(), target.getUTCMonth() + 1, 0)).getUTCDate();
  target.setUTCDate(Math.min(date.getUTCDate(), lastDay));
  return target;
}

// Mirrors backend Timeframe.resolveStartDate, anchored on the last point date.
function timeframeStartIso(timeframe: TimeframeOption, endIso: string): string | null {
  const end = new Date(`${endIso}T00:00:00Z`);
  switch (timeframe) {
    case '1M':
      return minusUtcMonths(end, 1).toISOString().slice(0, 10);
    case '3M':
      return minusUtcMonths(end, 3).toISOString().slice(0, 10);
    case 'YTD':
      return `${end.getUTCFullYear()}-01-01`;
    case '1Y':
      return minusUtcMonths(end, 12).toISOString().slice(0, 10);
    default:
      return null;
  }
}

export function sliceTimelineByTimeframe(
  timeline: PortfolioTimelineResponse | null | undefined,
  timeframe: TimeframeOption
): PortfolioTimelineResponse | null | undefined {
  if (!timeline?.points?.length) return timeline;
  const startIso = timeframeStartIso(timeframe, timeline.points[timeline.points.length - 1].date);
  if (!startIso) return timeline;
  const points = timeline.points.filter((pt) => pt.date >= startIso);
  return points.length === timeline.points.length ? timeline : { ...timeline, points };
}

export function formatTimelineChartPoints(
  timeline: PortfolioTimelineResponse | null | undefined,
  t: TFunction,
  locale: string
): ChartPoint[] {
  if (!timeline?.points?.length) return [];

  return timeline.points.map((pt) => {
    const utcNoonMs = parseUtcNoonMs(pt.date);
    const dateLabel = formatUtcDate(pt.date, locale, {
      day: 'numeric',
      month: 'short',
      year: 'numeric',
    });

    const contributors: ProfitContributor[] = (pt.contributors || []).map((c) => ({
      key: c.id,
      label: c.isOther ? t('chart.otherContributors') : c.symbol,
      assetType: c.category,
      valuation: normalizeZero(Math.round(c.valuationBase)),
      cost: normalizeZero(Math.round(c.costBase)),
      profit: normalizeZero(Math.round(c.gainBase)),
      returnContributionPct: c.returnContributionPct,
      sharePct: c.sharePct,
    }));

    return {
      timestamp: utcNoonMs,
      dateLabel,
      valuation: normalizeZero(Math.round(pt.value)),
      cost: normalizeZero(Math.round(pt.invested)),
      profit: normalizeZero(Math.round(pt.netProfit)),
      returnPct: pt.returnPct,
      isFuture: false,
      netP90: normalizeZero(Math.round(pt.value)),
      netP10: normalizeZero(Math.round(pt.value)),
      contributors,
    };
  });
}

const capitalize = (text: string) => text.replace(/^./, (c) => c.toUpperCase());

export function formatAnnualReportSummary(
  report: AnnualReportResponse | null | undefined,
  t: TFunction,
  locale: string
): AnnualSummaryData {
  const year = report?.year ?? new Date().getFullYear();
  const baseCurrency = report?.baseCurrency || 'PLN';

  if (!report) {
    return {
      year,
      records: [],
      ytdPortfolioValue: 0,
      ytdInvested: 0,
      ytdProfitGross: 0,
      ytdReturnGrossPct: 0,
      ytdProfitNet: 0,
      ytdReturnNetPct: 0,
      ytdRealReturnPct: null,
      ytdTwr: 0,
      avgCpi: null,
      baseCurrency,
    };
  }

  const { months, ytdTwrPct, ...rest } = report;
  const records: MonthlyReportRecord[] = months.map((m) => {
    const monthName = capitalize(
      new Date(Date.UTC(year, m.monthIndex, 1)).toLocaleDateString(locale, {
        month: 'long',
        timeZone: 'UTC',
      })
    );
    const shortName = capitalize(getShortMonthName(m.monthIndex, locale));

    const breakdown: MonthlyCategoryBreakdown[] = (m.breakdown || []).map(
      ({ categoryCode, ...rest }) => ({
        ...rest,
        category: formatCategoryName(categoryCode, t),
        color: CATEGORY_COLORS[categoryCode] || CATEGORY_COLORS.OTHER,
      })
    );

    const positions = (m.positions ?? []).map((p) => ({
      ...p,
      color: CATEGORY_COLORS[p.categoryCode] || CATEGORY_COLORS.OTHER,
    }));

    return {
      ...m,
      monthName,
      shortName,
      year,
      breakdown,
      positions,
      baseCurrency,
    };
  });

  return {
    ...rest,
    year,
    records,
    ytdTwr: ytdTwrPct,
    baseCurrency,
  };
}
