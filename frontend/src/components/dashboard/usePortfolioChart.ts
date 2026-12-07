import { useState, useMemo, useRef, useEffect, useCallback } from 'react';
import type { TFunction } from 'i18next';
import {
  LineStyle,
  AreaSeries,
  LineSeries,
  type DeepPartial,
  type ChartOptions,
  type IChartApi,
  type ISeriesApi,
  type MouseEventParams,
  type UTCTimestamp,
  type Time,
  type TickMarkType,
} from 'lightweight-charts';
import type {
  ChartPoint,
  ChartMetricMode,
  ProjectionHorizonOption,
} from '../../types/dashboard.ts';
import { getShortMonthName, normalizeChartTime } from '../../utils/domain/dates.ts';
import { toLocale } from '../../utils/format.ts';
import { createDarkChartOptions, useLightweightChart } from '../../hooks/useLightweightChart.ts';
import { unifyProjectionTimeScale } from '../../utils/projectionChartMapper.ts';
import {
  buildAreaSeriesData,
  buildCostSeriesData,
  buildProjectionSeriesData,
  formatChartAxisPrice,
  splitHistoryAndProjection,
  syncContributorSeries,
  syncTargetPriceLine,
  type ProcessedChartPoint,
  type TargetPriceLine,
} from './portfolioChartSeriesSync.ts';

interface ChartSeries {
  area: ISeriesApi<'Area'>;
  cost: ISeriesApi<'Line'>;
  median: ISeriesApi<'Line'>;
  p90: ISeriesApi<'Line'>;
  p10: ISeriesApi<'Line'>;
}

interface UsePortfolioChartParams {
  data: ChartPoint[];
  baseCurrency: string;
  metricMode: ChartMetricMode;
  projectionHorizon: ProjectionHorizonOption;
  targetGoal: number | null;
  showAttribution: boolean;
  t: TFunction;
  locale: string;
}

function findNearestChartPoint(
  processedData: ProcessedChartPoint[],
  rawTime: Time | unknown
): ProcessedChartPoint | null {
  const targetT = normalizeChartTime(rawTime);
  if (targetT <= 0 || processedData.length === 0) return null;

  let low = 0;
  let high = processedData.length - 1;
  while (low <= high) {
    const mid = (low + high) >> 1;
    const midT = Number(processedData[mid].utcTime);
    if (midT === targetT) {
      return processedData[mid];
    }
    if (midT < targetT) low = mid + 1;
    else high = mid - 1;
  }

  let bestPoint: ProcessedChartPoint | null = null;
  let bestDiff = Infinity;
  for (const idx of [high, low]) {
    if (idx >= 0 && idx < processedData.length) {
      const diff = Math.abs(Number(processedData[idx].utcTime) - targetT);
      if (diff <= 86400 * 3 && diff < bestDiff) {
        bestDiff = diff;
        bestPoint = processedData[idx];
      }
    }
  }
  return bestPoint;
}

export function usePortfolioChart({
  data,
  baseCurrency,
  metricMode,
  projectionHorizon,
  targetGoal,
  showAttribution,
  t,
  locale,
}: UsePortfolioChartParams) {
  const chartContainerRef = useRef<HTMLDivElement | null>(null);
  const [hoveredPoint, setHoveredPoint] = useState<ProcessedChartPoint | null>(null);
  const [todayXCoord, setTodayXCoord] = useState<number | null>(null);

  const isProjectionActive = projectionHorizon !== 'OFF';

  const processedData = useMemo<ProcessedChartPoint[]>(() => {
    if (!data || data.length === 0) return [];
    const scaledData = isProjectionActive ? unifyProjectionTimeScale(data) : data;
    let lastTime = 0;
    return scaledData.map((d) => {
      let utc = Math.floor(d.timestamp / 1000);
      if (utc <= lastTime) {
        utc = lastTime + 86400;
      }
      lastTime = utc;
      return { ...d, utcTime: utc as UTCTimestamp };
    });
  }, [data, isProjectionActive]);

  const latestHistoricalPoint = useMemo(
    () => processedData.findLast((d) => !d.isFuture) ?? null,
    [processedData]
  );

  const todayUtcTime = latestHistoricalPoint?.utcTime;

  const finalFuturePoint = data.findLast((d) => d.isFuture);

  const clearTodayRadiusSec = useMemo(() => {
    if (!isProjectionActive || !todayUtcTime || !finalFuturePoint) return 0;
    const futurePointsCount = processedData.reduce(
      (count, point) => (point.isFuture ? count + 1 : count),
      0
    );
    if (futurePointsCount <= 0) return 86400 * 25;
    const finalFutureSec = Math.floor(finalFuturePoint.timestamp / 1000);
    const stepSec = Math.max(86400, (finalFutureSec - todayUtcTime) / futurePointsCount);
    return Math.max(86400 * 25, stepSec * Math.max(2.2, processedData.length * 0.042));
  }, [isProjectionActive, todayUtcTime, finalFuturePoint, processedData]);

  const goalProb = finalFuturePoint?.goalProbability;

  const latestRef = useRef({ processedData, todayUtcTime });
  const seriesRef = useRef<ChartSeries | null>(null);
  const contributorSeriesRef = useRef<ISeriesApi<'Line'>[]>([]);
  const targetPriceLineRef = useRef<TargetPriceLine | null>(null);
  const lastFittedChartRef = useRef<IChartApi | null>(null);
  const lastFittedDataRef = useRef<ProcessedChartPoint[] | null>(null);

  useEffect(() => {
    latestRef.current = { processedData, todayUtcTime };
  }, [processedData, todayUtcTime]);

  const chartOptions = useMemo<DeepPartial<ChartOptions>>(
    () =>
      createDarkChartOptions({
        height: 290,
        backgroundColor: '#121826',
        crosshair: {
          vertLine: {
            color: '#38bdf8',
            width: 1,
            style: LineStyle.Dashed,
            labelBackgroundColor: '#0284c7',
          },
          horzLine: {
            color: '#38bdf8',
            width: 1,
            style: LineStyle.Dashed,
            labelBackgroundColor: '#0284c7',
          },
        },
        timeScale: {
          rightOffset: 0,
          minBarSpacing: 0.02,
          fixLeftEdge: true,
          fixRightEdge: true,
          tickMarkFormatter: (time: Time, tickMarkType: TickMarkType) => {
            const tSec = normalizeChartTime(time);
            if (clearTodayRadiusSec > 0 && todayUtcTime && Math.abs(tSec - todayUtcTime) < clearTodayRadiusSec) {
              return '';
            }
            const d = new Date(tSec * 1000);
            if (tickMarkType === 0) return `${d.getUTCFullYear()}`;
            if (tickMarkType === 2) return '';
            return d.getUTCMonth() === 0
              ? `${d.getUTCFullYear()}`
              : getShortMonthName(d.getUTCMonth(), locale);
          },
        },
        rightPriceScale: {
          scaleMargins: { top: 0.12, bottom: 0.12 },
        },
        priceFormatter: (val: number) =>
          formatChartAxisPrice(val, metricMode, showAttribution, toLocale(locale)),
        locale: toLocale(locale),
      }),
    [clearTodayRadiusSec, todayUtcTime, locale, metricMode, showAttribution]
  );

  const syncTodayCoord = useCallback((chart: IChartApi | null) => {
    const tSec = latestRef.current.todayUtcTime;
    if (!tSec || !chart) {
      setTodayXCoord(null);
      return;
    }
    const coord = chart.timeScale().timeToCoordinate(tSec);
    setTodayXCoord(coord != null && coord > 0 ? coord : null);
  }, []);

  const onChartCreated = useCallback(
    (chart: IChartApi) => {
      const hidden = { lastValueVisible: false, priceLineVisible: false, title: '' };
      const band = { color: '#38bdf8', lineStyle: LineStyle.Dotted, lineWidth: 1, ...hidden } as const;
      seriesRef.current = {
        area: chart.addSeries(AreaSeries, { lineWidth: 2, ...hidden }),
        cost: chart.addSeries(LineSeries, {
          color: '#71717a',
          lineStyle: LineStyle.Dashed,
          lineWidth: 1,
          ...hidden,
        }),
        median: chart.addSeries(LineSeries, {
          color: '#38bdf8',
          lineWidth: 2,
          priceLineColor: '#38bdf8',
          priceLineStyle: LineStyle.Dashed,
        }),
        p90: chart.addSeries(LineSeries, band),
        p10: chart.addSeries(LineSeries, band),
      };

      const handleTimeScaleChange = () => syncTodayCoord(chart);
      const handleCrosshairMove = (param: MouseEventParams<Time>) => {
        if (!param.time) {
          setHoveredPoint(null);
          return;
        }
        setHoveredPoint(findNearestChartPoint(latestRef.current.processedData, param.time));
      };

      chart.timeScale().subscribeVisibleTimeRangeChange(handleTimeScaleChange);
      chart.timeScale().subscribeVisibleLogicalRangeChange(handleTimeScaleChange);
      chart.subscribeCrosshairMove(handleCrosshairMove);

      return () => {
        chart.timeScale().unsubscribeVisibleTimeRangeChange(handleTimeScaleChange);
        chart.timeScale().unsubscribeVisibleLogicalRangeChange(handleTimeScaleChange);
        chart.unsubscribeCrosshairMove(handleCrosshairMove);
        seriesRef.current = null;
        contributorSeriesRef.current = [];
        targetPriceLineRef.current = null;
        lastFittedChartRef.current = null;
        lastFittedDataRef.current = null;
      };
    },
    [syncTodayCoord]
  );

  const handleChartResize = useCallback(
    (chart: IChartApi) => {
      chart.timeScale().fitContent();
      syncTodayCoord(chart);
    },
    [syncTodayCoord]
  );

  const chartRef = useLightweightChart({
    containerRef: chartContainerRef,
    options: chartOptions,
    enabled: processedData.length > 0,
    onChartCreated,
    onResize: handleChartResize,
  });

  useEffect(() => {
    const chart = chartRef.current;
    const series = seriesRef.current;
    if (!chart || !series || processedData.length === 0) return;
    const { area: areaSeries, cost: costSeries, median: medianSeries, p90: p90Series, p10: p10Series } = series;

    const { pastData, futureData } = splitHistoryAndProjection(processedData, latestHistoricalPoint);

    areaSeries.applyOptions({
      lineColor: showAttribution ? '#10b981' : '#34d399',
      topColor: showAttribution ? 'rgba(16, 185, 129, 0.25)' : 'rgba(52, 211, 153, 0.35)',
      bottomColor: 'rgba(52, 211, 153, 0.0)',
      title: '',
    });
    areaSeries.setData(buildAreaSeriesData(pastData, metricMode, showAttribution));

    const showCost = metricMode === 'PLN' && !showAttribution;
    costSeries.applyOptions({ visible: showCost });
    costSeries.setData(buildCostSeriesData(processedData, showCost));

    contributorSeriesRef.current = syncContributorSeries(
      chart,
      contributorSeriesRef.current,
      latestHistoricalPoint,
      pastData,
      { showAttribution, metricMode, baseCurrency, locale: toLocale(locale) }
    );

    const showProjectionSeries = isProjectionActive && futureData.length > 0;
    medianSeries.applyOptions({
      visible: showProjectionSeries,
      lastValueVisible: showProjectionSeries,
      priceLineVisible: showProjectionSeries,
      title: showProjectionSeries ? t('chart.medianP50') : '',
    });
    p90Series.applyOptions({ visible: showProjectionSeries });
    p10Series.applyOptions({ visible: showProjectionSeries });

    const projection = showProjectionSeries
      ? buildProjectionSeriesData(futureData, metricMode, showAttribution)
      : { median: [], p90: [], p10: [] };
    medianSeries.setData(projection.median);
    p90Series.setData(projection.p90);
    p10Series.setData(projection.p10);

    const hostSeries = showProjectionSeries ? medianSeries : areaSeries;
    const otherSeries = showProjectionSeries ? areaSeries : medianSeries;
    targetPriceLineRef.current = syncTargetPriceLine(
      targetPriceLineRef.current,
      hostSeries,
      otherSeries,
      targetGoal,
      metricMode === 'PLN' && !showAttribution,
      t
    );
    chart.priceScale('right').applyOptions({ autoScale: true });

    if (lastFittedChartRef.current !== chart || lastFittedDataRef.current !== processedData) {
      chart.timeScale().fitContent();
      lastFittedChartRef.current = chart;
      lastFittedDataRef.current = processedData;
    }
    syncTodayCoord(chart);
  }, [
    chartRef,
    processedData,
    metricMode,
    baseCurrency,
    isProjectionActive,
    targetGoal,
    latestHistoricalPoint,
    showAttribution,
    locale,
    t,
    syncTodayCoord,
  ]);

  const activeHoveredPoint =
    hoveredPoint && processedData.includes(hoveredPoint) ? hoveredPoint : null;
  const activeAttributionPoint =
    activeHoveredPoint && !activeHoveredPoint.isFuture
      ? activeHoveredPoint
      : latestHistoricalPoint;

  return {
    chartRef,
    chartContainerRef,
    hoveredPoint: activeHoveredPoint,
    todayXCoord: todayUtcTime && processedData.length > 0 ? todayXCoord : null,
    isProjectionActive,
    latestHistoricalPoint,
    goalProb,
    activeAttributionPoint,
  };
}

export type PortfolioChartState = ReturnType<typeof usePortfolioChart>;
