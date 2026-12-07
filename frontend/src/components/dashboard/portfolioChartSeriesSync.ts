import {
  LineSeries,
  LineStyle,
  type AutoscaleInfo,
  type IChartApi,
  type IPriceLine,
  type ISeriesApi,
  type UTCTimestamp,
} from 'lightweight-charts';
import type { TFunction } from 'i18next';
import type { ChartMetricMode, ChartPoint, ProfitContributor } from '../../types/dashboard.ts';
import {
  formatCompactNumber,
  formatNumberWithSpaces,
  formatSignedFixedPercent,
  formatSignedNumberWithSpaces,
  formatSignedPercentPoints,
} from '../../utils/format.ts';

export const CONTRIBUTOR_COLORS = ['#f59e0b', '#38bdf8', '#2dd4bf', '#fb7185', '#fb923c', '#94a3b8'];

export interface ProcessedChartPoint extends ChartPoint {
  utcTime: UTCTimestamp;
}

export interface TargetPriceLine {
  series: ISeriesApi<'Area' | 'Line'>;
  line: IPriceLine;
}

interface SeriesPoint {
  time: UTCTimestamp;
  value: number;
}

export function formatChartPrice(
  val: number,
  metricMode: ChartMetricMode,
  showAttribution: boolean,
  baseCurrency: string,
  locale?: string
): string {
  if (metricMode === 'PLN') {
    return showAttribution
      ? `${formatSignedNumberWithSpaces(val)} ${baseCurrency}`
      : `${formatNumberWithSpaces(val)} ${baseCurrency}`;
  }
  return formatSignedFixedPercent(val, 2, true, locale);
}

export function formatChartAxisPrice(
  val: number,
  metricMode: ChartMetricMode,
  showAttribution: boolean,
  locale?: string
): string {
  if (metricMode === 'PLN') {
    return formatCompactNumber(val, locale, showAttribution);
  }
  return formatSignedFixedPercent(val, 2, true, locale);
}

export function formatContributorAxisValue(
  val: number,
  metricMode: ChartMetricMode,
  baseCurrency: string,
  locale?: string
): string {
  return metricMode === 'PLN'
    ? `${formatSignedNumberWithSpaces(val)} ${baseCurrency}`
    : formatSignedPercentPoints(val, 2, locale);
}

export function formatContributorValue(
  contributor: Pick<ProfitContributor, 'profit' | 'returnContributionPct'>,
  metricMode: ChartMetricMode,
  baseCurrency: string,
  locale?: string
): string {
  return formatContributorAxisValue(
    metricMode === 'PLN' ? contributor.profit : contributor.returnContributionPct,
    metricMode,
    baseCurrency,
    locale
  );
}

export function splitHistoryAndProjection(
  processedData: ProcessedChartPoint[],
  latestHistoricalPoint: ProcessedChartPoint | null
) {
  const pastData = processedData.filter((d) => !d.isFuture);
  const futureData = processedData.filter((d) => d.isFuture);
  if (latestHistoricalPoint && futureData.length > 0) {
    futureData.unshift(latestHistoricalPoint);
  }
  return { pastData, futureData };
}

export function buildAreaSeriesData(
  pastData: ProcessedChartPoint[],
  metricMode: ChartMetricMode,
  showAttribution: boolean
): SeriesPoint[] {
  return pastData.map((d) => ({
    time: d.utcTime,
    value: metricMode === 'PLN' ? (showAttribution ? d.profit : d.valuation) : d.returnPct,
  }));
}

export function buildCostSeriesData(processedData: ProcessedChartPoint[], visible: boolean): SeriesPoint[] {
  return visible ? processedData.map((d) => ({ time: d.utcTime, value: d.cost })) : [];
}

export function buildProjectionSeriesData(
  futureData: ProcessedChartPoint[],
  metricMode: ChartMetricMode,
  showAttribution: boolean
) {
  const build = (
    net: (d: ProcessedChartPoint) => number | undefined,
    ret: (d: ProcessedChartPoint) => number | undefined
  ): SeriesPoint[] =>
    futureData.map((d) => {
      let value: number;
      if (metricMode === 'PLN') {
        value = net(d) ?? d.valuation;
        if (showAttribution) value -= d.cost;
      } else {
        value = ret(d) ?? d.returnPct;
      }
      return { time: d.utcTime, value };
    });
  return {
    median: build((d) => d.valuation, (d) => d.returnPct),
    p90: build((d) => d.netP90, (d) => d.returnP90),
    p10: build((d) => d.netP10, (d) => d.returnP10),
  };
}

export function syncContributorSeries(
  chart: IChartApi,
  existing: ISeriesApi<'Line'>[],
  latestHistoricalPoint: ProcessedChartPoint | null,
  pastData: ProcessedChartPoint[],
  options: { showAttribution: boolean; metricMode: ChartMetricMode; baseCurrency: string; locale?: string }
): ISeriesApi<'Line'>[] {
  for (const series of existing) {
    chart.removeSeries(series);
  }
  if (!options.showAttribution || !latestHistoricalPoint?.contributors) return [];

  return latestHistoricalPoint.contributors.map((c, idx) => {
    const series = chart.addSeries(LineSeries, {
      color: CONTRIBUTOR_COLORS[idx % CONTRIBUTOR_COLORS.length],
      lineWidth: 2,
      lastValueVisible: false,
      priceLineVisible: false,
      title: '',
      priceFormat: {
        type: 'custom',
        formatter: (val: number) =>
          options.metricMode === 'PLN'
            ? formatCompactNumber(val, options.locale, true)
            : formatSignedPercentPoints(val, 2, options.locale),
      },
    });
    series.setData(
      pastData.map((d) => {
        const match = d.contributors?.find((item) => item.key === c.key);
        return {
          time: d.utcTime,
          value: match
            ? options.metricMode === 'PLN'
              ? match.profit
              : match.returnContributionPct
            : 0,
        };
      })
    );
    return series;
  });
}

export function syncTargetPriceLine(
  existing: TargetPriceLine | null,
  hostSeries: ISeriesApi<'Area' | 'Line'>,
  otherSeries: ISeriesApi<'Area' | 'Line'>,
  targetGoal: number | null,
  visible: boolean,
  t: TFunction
): TargetPriceLine | null {
  if (existing) {
    existing.series.removePriceLine(existing.line);
  }
  const activeGoal = visible && targetGoal && targetGoal > 0 ? targetGoal : null;
  otherSeries.applyOptions({ autoscaleInfoProvider: undefined });
  hostSeries.applyOptions({
    autoscaleInfoProvider: activeGoal
      ? (original: () => AutoscaleInfo | null) => {
          const res = original();
          if (!res) return null;
          const priceRange = res.priceRange
            ? {
                minValue: Math.min(res.priceRange.minValue, activeGoal),
                maxValue: Math.max(res.priceRange.maxValue, activeGoal),
              }
            : { minValue: activeGoal, maxValue: activeGoal };
          return { ...res, priceRange };
        }
      : undefined,
  });
  if (!activeGoal) return null;
  const line = hostSeries.createPriceLine({
    price: activeGoal,
    color: '#f59e0b',
    lineWidth: 2,
    lineStyle: LineStyle.Dashed,
    axisLabelVisible: true,
    title: t('chart.goal'),
  });
  return { series: hostSeries, line };
}
