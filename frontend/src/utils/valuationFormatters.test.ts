import { describe, expect, it } from 'vitest';
import type { TFunction } from 'i18next';
import { BOND_FAMILIES } from '../test/fixtures.ts';
import {
  formatAnnualReportSummary,
  formatTimelineChartPoints,
  formatValuationPositions,
  formatValuationSummary,
  sliceTimelineByTimeframe,
} from './valuationFormatters.ts';
import type {
  AnnualReportResponse,
  PortfolioTimelineResponse,
  PortfolioValuationResponse,
  ValuationPositionDto,
  ValuationSubPositionDto,
  ValuationSummaryDto,
} from '../types/valuation.types.ts';

const t = ((key: string, vars: Record<string, unknown> = {}) => {
  const entries = Object.entries(vars).map(([k, v]) => `${k}=${v}`).join(',');
  return entries ? `${key}(${entries})` : key;
}) as unknown as TFunction;

const summaryDto = (over: Partial<ValuationSummaryDto> = {}): ValuationSummaryDto => ({
  totalValue: 0,
  totalInvested: 0,
  netProfit: 0,
  netProfitPct: 0,
  grossProfit: 0,
  taxPaid: 0,
  dailyChange: 0,
  dailyChangePct: 0,
  xirrPct: null,
  realProfitAmount: null,
  realReturnPct: null,
  realXirrPct: null,
  positionsCount: 0,
  ...over,
});

const subPositionDto = (over: Partial<ValuationSubPositionDto> = {}): ValuationSubPositionDto => ({
  id: 'sub',
  transactionId: null,
  label: '',
  date: null,
  quantity: 0,
  txPrice: 0,
  txCurrency: 'PLN',
  sharePercent: 0,
  investedBase: 0,
  valueBase: 0,
  profitBase: 0,
  profitPct: 0,
  xirrPct: null,
  currentPriceNative: 0,
  bondRate: null,
  bondMargin: null,
  fxDecomposition: null,
  ...over,
});

const positionDto = (over: Partial<ValuationPositionDto> = {}): ValuationPositionDto => ({
  id: 'pos',
  instrumentId: null,
  symbol: '',
  name: '',
  category: 'ETF',
  categoryCode: 'OTHER',
  quoteCurrency: 'PLN',
  quantity: 0,
  currentPriceNative: 0,
  valueBase: 0,
  investedBase: 0,
  profitBase: 0,
  profitPct: 0,
  dailyChangePct: 0,
  allocationPct: 0,
  xirrPct: null,
  bondFamily: null,
  bondRate: null,
  bondRateMin: null,
  bondRateMax: null,
  bondMargin: null,
  isPriceUnavailable: false,
  isCpiUnavailable: false,
  subPositionsType: 'PURCHASES',
  fxDecomposition: null,
  subPositions: [],
  ...over,
});

describe('valuationFormatters', () => {
  it('formats fallback summary when response is null', () => {
    const summary = formatValuationSummary(null, t);
    expect(summary.portfolioValueFormatted).toBe('0 PLN');
    expect(summary.totalProfitAmountFormatted).toBe('0 PLN');
    expect(summary.positionCount).toBe(0);
    expect(summary.taxMode).toBe('NETTO');
  });

  it('formats NETTO Belka note, omits it in BRUTTO, and formats XIRR percent', () => {
    const resp: PortfolioValuationResponse = {
      portfolioId: 'p1',
      baseCurrency: 'PLN',
      taxMode: 'NETTO',
      summary: summaryDto({
        totalValue: 10961,
        totalInvested: 10000,
        grossProfit: 1200,
        netProfit: 1096,
        netProfitPct: 10.96,
        taxPaid: 104,
        xirrPct: 12.92,
        positionsCount: 2,
      }),
      positions: [],
    };

    const netto = formatValuationSummary(resp, t);
    expect(netto.portfolioValueFormatted).toBe('10 961 PLN');
    expect(netto.totalProfitAmountFormatted).toBe('+1 096 PLN');
    expect(netto.taxNoteFormatted).toBe('dashboard.belkaTaxNote(amount=104 PLN)');
    expect(netto.totalProfitPercentFormatted).toContain('12.9%');

    const brutto = formatValuationSummary({ ...resp, taxMode: 'BRUTTO', summary: summaryDto() }, t);
    expect(brutto.taxNoteFormatted).toBeUndefined();
  });

  it('maps bond and equity positions, decimal xirr, sub-position profit, and NBP_REF descriptions', () => {
    const resp: PortfolioValuationResponse = {
      portfolioId: 'p1',
      baseCurrency: 'PLN',
      taxMode: 'NETTO',
      summary: summaryDto({ totalValue: 2000, positionsCount: 3 }),
      positions: [
        positionDto({
          id: 'pos-bond',
          symbol: 'EDO',
          category: 'BOND',
          bondFamily: 'EDO',
          bondRateMin: 6.5,
          bondRateMax: 6.5,
          quantity: 10,
          valueBase: 1055,
          profitBase: -0.3,
          profitPct: -0.03,
          xirrPct: 6.2,
          isCpiUnavailable: true,
          subPositions: [
            subPositionDto({
              id: 's1',
              label: '2025',
              quantity: 10,
              valueBase: 1000,
              profitBase: -0.3,
              profitPct: -0.03,
              xirrPct: 6.2,
              transactionId: 'tx-1',
            }),
          ],
        }),
        positionDto({
          id: 'pos-ror',
          symbol: 'ROR',
          category: 'BOND',
          bondFamily: 'ROR',
          bondRateMin: 5,
          bondRateMax: 5,
        }),
        positionDto({
          id: 'pos-eq',
          symbol: 'SXR8.DE',
          category: 'ETF',
          quoteCurrency: 'EUR',
          xirrPct: 14.5,
          fxDecomposition: { quoteCurrency: 'EUR', baseCurrency: 'PLN', marketReturnPct: 15.0, fxReturnPct: 2.7 },
        }),
      ],
    };

    const positions = formatValuationPositions(resp, t, 'en-US', BOND_FAMILIES);
    expect(positions[0].type).toBe('BOND');
    expect(positions[0].ticker).toBe('dashboard.bondName.EDO');
    expect(positions[0].name).toBe('dashboard.antiInflation');
    expect(positions[0].isCpiUnavailable).toBe(true);
    expect(positions[0].xirr).toBeCloseTo(0.062, 9);
    expect(positions[0].subPositions?.[0].isProfit).toBe(false);

    expect(positions[1].ticker).toBe('dashboard.bondName.ROR');
    expect(positions[1].name).toBe('dashboard.variableRate');

    expect(positions[2].ticker).toBe('SXR8.DE');
    expect(positions[2].fxDecomposition).toStrictEqual({ marketReturnPct: 15.0, fxReturnPct: 2.7 });
  });

  it('rounds timeline chart valuations and translates annual report categories', () => {
    const timeline: PortfolioTimelineResponse = {
      portfolioId: 'p1',
      baseCurrency: 'PLN',
      taxMode: 'NETTO',
      timeframe: 'MAX',
      contributors: [],
      points: [
        {
          date: '2026-01-15',
          invested: 1000,
          value: 1120.4,
          netProfit: 120.4,
          returnPct: 12.04,
          contributors: [],
        },
      ],
    };
    expect(formatTimelineChartPoints(timeline, t, 'pl-PL')[0].valuation).toBe(1120);

    const report: AnnualReportResponse = {
      portfolioId: 'p1',
      baseCurrency: 'PLN',
      taxMode: 'NETTO',
      year: 2026,
      availableYears: [2026],
      ytdPortfolioValue: 12000,
      ytdInvested: 10000,
      ytdProfitGross: 2000,
      ytdReturnGrossPct: 20,
      ytdProfitNet: 1620,
      ytdReturnNetPct: 16.2,
      ytdRealReturnPct: 13.0,
      ytdTwrPct: 15.5,
      avgCpi: 3.2,
      months: [
        {
          monthIndex: 0,
          portfolioValue: 12000,
          investedTotal: 10000,
          profitGross: 2000,
          returnGrossPct: 20,
          profitNet: 1620,
          returnNetPct: 16.2,
          profitNetMom: 200,
          returnNetMomPct: 2.0,
          cpiInflation: 3.2,
          realProfitPct: 13.0,
          status: 'RECORDED',
          breakdown: [
            {
              categoryCode: 'SP500',
              invested: 10000,
              currentValue: 12000,
              profitGross: 2000,
              profitNet: 1620,
              returnGrossPct: 20,
              returnNetPct: 16.2,
              sharePct: 100,
            },
          ],
        },
      ],
    };

    const summary = formatAnnualReportSummary(report, t, 'en-US');
    expect(summary.records[0].breakdown[0].category).toBe('S&P 500');
  });
});

describe('sliceTimelineByTimeframe', () => {
  const point = (date: string) => ({
    date,
    invested: 0,
    value: 0,
    netProfit: 0,
    returnPct: 0,
    contributors: [],
  });
  const timeline: PortfolioTimelineResponse = {
    portfolioId: 'p1',
    baseCurrency: 'PLN',
    taxMode: 'NETTO',
    timeframe: 'MAX',
    contributors: [],
    points: ['2025-01-31', '2025-12-15', '2026-01-01', '2026-02-28', '2026-03-31'].map(point),
  };
  const dates = (tf: Parameters<typeof sliceTimelineByTimeframe>[1]) =>
    sliceTimelineByTimeframe(timeline, tf)?.points.map((p) => p.date);

  it('returns the full timeline for MAX', () => {
    expect(sliceTimelineByTimeframe(timeline, 'MAX')).toBe(timeline);
  });

  it('cuts from the start of the window anchored on the last point', () => {
    expect(dates('1M')).toEqual(['2026-02-28', '2026-03-31']);
    expect(dates('3M')).toEqual(['2026-01-01', '2026-02-28', '2026-03-31']);
    expect(dates('YTD')).toEqual(['2026-01-01', '2026-02-28', '2026-03-31']);
    expect(dates('1Y')).toEqual(['2025-12-15', '2026-01-01', '2026-02-28', '2026-03-31']);
  });
});
