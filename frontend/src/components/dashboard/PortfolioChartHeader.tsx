import React from 'react';
import { useTranslation } from 'react-i18next';
import { ChevronDown, ChevronUp, Info, Layers, LineChart, Maximize2, Sparkles, Target } from 'lucide-react';
import type {
  ChartMetricMode,
  InflationAdjustMode,
  ProjectionHorizonOption,
  TaxMode,
  TimeframeOption,
} from '../../types/dashboard.ts';
import {
  formatNumberWithSpaces,
  formatSignedFixedPercent,
  formatSignedNumberWithSpaces,
} from '../../utils/reportsFormatters.ts';
import type { ProcessedChartPoint } from './portfolioChartSeriesSync.ts';

const TIMEFRAMES: TimeframeOption[] = ['1M', '3M', 'YTD', '1Y', 'MAX'];
const PROJECTIONS: ProjectionHorizonOption[] = ['3Y', '5Y', '10Y', '20Y'];

const SEGMENT_CLASS = 'flex items-center bg-[#10121a] border border-zinc-800 rounded-lg p-0.5 text-xs font-mono';
const SEGMENT_BUTTON_CLASS = 'px-2 py-0.5 rounded-md text-[11px] font-medium transition cursor-pointer';
const ICON_BUTTON_CLASS =
  'p-1 rounded-lg bg-zinc-900 border border-zinc-800 text-zinc-400 hover:text-zinc-200 transition cursor-pointer';

interface PortfolioChartHeaderProps {
  baseCurrency: string;
  taxMode: TaxMode;
  metricMode: ChartMetricMode;
  onMetricModeChange: (mode: ChartMetricMode) => void;
  timeframe: TimeframeOption;
  onTimeframeChange: (tf: TimeframeOption) => void;
  projectionHorizon: ProjectionHorizonOption;
  onProjectionHorizonChange: (horizon: ProjectionHorizonOption) => void;
  inflationAdjustMode: InflationAdjustMode;
  onInflationAdjustModeChange?: (mode: InflationAdjustMode) => void;
  targetGoal: number | null;
  isProjectionActive: boolean;
  goalProb?: number;
  weightedTer?: number | null;
  diversifiedVol?: number | null;
  latestHistoricalPoint: ProcessedChartPoint | null;
  hoveredPoint: ProcessedChartPoint | null;
  showAttribution: boolean;
  onToggleAttribution: () => void;
  onFitContent: () => void;
  isCollapsed: boolean;
  onToggleCollapsed: () => void;
}

export const PortfolioChartHeader: React.FC<PortfolioChartHeaderProps> = ({
  baseCurrency,
  taxMode,
  metricMode,
  onMetricModeChange,
  timeframe,
  onTimeframeChange,
  projectionHorizon,
  onProjectionHorizonChange,
  inflationAdjustMode,
  onInflationAdjustModeChange,
  targetGoal,
  isProjectionActive,
  goalProb,
  weightedTer,
  diversifiedVol,
  latestHistoricalPoint,
  hoveredPoint,
  showAttribution,
  onToggleAttribution,
  onFitContent,
  isCollapsed,
  onToggleCollapsed,
}) => {
  const { t, i18n } = useTranslation();

  return (
    <div className="px-4 py-3 flex flex-col md:flex-row md:items-center justify-between gap-3 border-b border-zinc-800/80">
      <div className="min-w-0 flex-1">
        <div className="flex flex-wrap items-center gap-2">
          <LineChart className="w-4 h-4 text-emerald-400" />
          <span className="text-xs font-bold text-zinc-200">
            {isProjectionActive ? t('chart.titleProjection') : t('chart.titleHistory')}
          </span>
          <span className="text-[10px] font-mono text-zinc-400 bg-zinc-800/80 px-1.5 py-0.5 rounded border border-zinc-700/60">
            {taxMode === 'NETTO' ? t('chart.taxNettoBadge') : t('chart.taxBruttoBadge')}
          </span>
          {inflationAdjustMode === 'REAL' && (
            <span className="text-[10px] font-mono text-amber-300 bg-amber-950/70 px-1.5 py-0.5 rounded border border-amber-800/60">
              {t('chart.realBadge')}
            </span>
          )}
          {isProjectionActive && (
            <span className="text-[10px] font-mono text-sky-400 bg-sky-950/60 px-1.5 py-0.5 rounded border border-sky-800/60 flex items-center gap-1">
              <Sparkles className="w-3 h-3" />
              {t('chart.projectionHorizonBadge', { years: projectionHorizon.replace('Y', '') })}
            </span>
          )}
          {targetGoal != null && targetGoal > 0 && isProjectionActive && goalProb !== undefined && (
            <span
              className={`text-[10px] font-mono px-1.5 py-0.5 rounded border flex items-center gap-1 ${
                goalProb >= 70
                  ? 'bg-emerald-950/80 text-emerald-300 border-emerald-700/60'
                  : goalProb >= 40
                  ? 'bg-amber-950/80 text-amber-300 border-amber-700/60'
                  : 'bg-rose-950/80 text-rose-300 border-rose-700/60'
              }`}
            >
              <Target className="w-3 h-3 text-purple-400" />{' '}
              {t('chart.targetGoalBadge', { val: formatNumberWithSpaces(targetGoal / 1000) })}{' '}
              <span className="font-bold">{t('chart.targetGoalChance', { prob: goalProb })}</span>
            </span>
          )}
          {isProjectionActive && (
            <div className="relative group inline-flex items-center">
              <button
                type="button"
                className="text-zinc-500 hover:text-zinc-300 transition cursor-pointer p-0.5"
                aria-label={t('chart.equityParams')}
              >
                <Info className="w-3.5 h-3.5" />
              </button>
              <div className="absolute left-0 top-full mt-1.5 hidden group-hover:flex flex-col gap-1 z-50 bg-zinc-900 border border-zinc-700/80 rounded-lg p-2.5 shadow-2xl text-[11px] font-mono text-zinc-300 w-64 backdrop-blur-md pointer-events-none">
                <span className="font-semibold text-white border-b border-zinc-800 pb-1">
                  {t('chart.equityParams')}
                </span>
                <div className="flex justify-between">
                  <span className="text-zinc-400">{t('chart.weightedTer')}</span>
                  <span className="font-semibold text-sky-300">
                    {weightedTer != null ? `${weightedTer.toFixed(2)}%` : '—'}
                  </span>
                </div>
                <div className="flex justify-between pt-1 border-t border-zinc-800">
                  <span className="text-zinc-400">{t('chart.volatility')}</span>
                  <span className="font-semibold text-emerald-300">
                    {diversifiedVol != null ? `${diversifiedVol.toFixed(1)}%` : '—'}
                  </span>
                </div>
                <span className="text-[10px] text-zinc-500 mt-0.5 leading-tight">
                  {t('chart.equityParamsHelp')}
                </span>
              </div>
            </div>
          )}
        </div>

        <div className="flex flex-wrap items-baseline gap-3 mt-1.5 min-h-[26px]">
          {latestHistoricalPoint && (
            <div className="flex items-baseline gap-1.5 shrink-0">
              {metricMode === 'PERCENT' ? (
                <>
                  <span className="text-[10px] font-mono uppercase text-zinc-400 font-medium">
                    {t('chart.currentReturn')}
                  </span>
                  <span
                    className={`text-base font-bold font-mono ${
                      latestHistoricalPoint.returnPct >= 0 ? 'text-emerald-400' : 'text-rose-400'
                    }`}
                  >
                    {formatSignedFixedPercent(latestHistoricalPoint.returnPct, 2)}
                  </span>
                  <span className="text-xs font-mono font-medium text-zinc-400">
                    ({formatSignedNumberWithSpaces(latestHistoricalPoint.profit)} {baseCurrency})
                  </span>
                </>
              ) : (
                <>
                  <span className="text-[10px] font-mono uppercase text-zinc-400 font-medium">
                    {t('chart.currentValuation')}
                  </span>
                  <span className="text-base font-bold font-mono text-white">
                    {formatNumberWithSpaces(latestHistoricalPoint.valuation)} {baseCurrency}
                  </span>
                  <span
                    className={`text-xs font-mono font-semibold ${
                      latestHistoricalPoint.profit >= 0 ? 'text-emerald-400' : 'text-rose-400'
                    }`}
                  >
                    {formatSignedNumberWithSpaces(latestHistoricalPoint.profit)} {baseCurrency} (
                    {formatSignedFixedPercent(latestHistoricalPoint.returnPct, 2)})
                  </span>
                </>
              )}
            </div>
          )}

          {hoveredPoint && (
            <div className="flex items-baseline gap-2 bg-[#1c2233] px-2 py-0.5 rounded-md border border-sky-800/80 text-xs font-mono shrink-0">
              <span className="text-sky-300 font-semibold text-[11px]">
                {hoveredPoint.isFuture ? `${t('chart.projection')} ` : ''}
                {hoveredPoint.dateLabel}
              </span>
              <span className="text-white font-bold">
                {formatNumberWithSpaces(hoveredPoint.valuation)} {baseCurrency}
              </span>
              <span className="text-zinc-400 text-[11px]">
                ({t('chart.costBasisLabel')}: {formatNumberWithSpaces(hoveredPoint.cost)})
              </span>
            </div>
          )}
        </div>
      </div>

      <div className="flex flex-wrap items-center gap-2 self-start md:self-auto">
        <div className={SEGMENT_CLASS}>
          {(['PLN', 'PERCENT'] as const).map((mode) => (
            <button
              key={mode}
              type="button"
              aria-pressed={metricMode === mode}
              onClick={() => onMetricModeChange(mode)}
              className={`${SEGMENT_BUTTON_CLASS} ${
                metricMode === mode
                  ? 'bg-zinc-800 text-emerald-400 font-bold border border-zinc-700/80 shadow-xs'
                  : 'text-zinc-400 hover:text-zinc-200'
              }`}
            >
              {mode === 'PLN' ? baseCurrency : t('chart.metricReturn')}
            </button>
          ))}
        </div>

        <button
          type="button"
          aria-pressed={showAttribution}
          onClick={onToggleAttribution}
          title={t('chart.profitAttributionTitle')}
          className={`px-2 py-1 rounded-lg border text-xs font-mono font-medium transition cursor-pointer flex items-center gap-1.5 ${
            showAttribution
              ? 'bg-amber-500/20 text-amber-300 font-bold border-amber-500/50 shadow-xs'
              : 'bg-[#10121a] border-zinc-800 text-zinc-400 hover:text-zinc-200'
          }`}
        >
          <Layers className="w-3.5 h-3.5" />
          <span>{t('chart.profitAttribution')}</span>
        </button>

        {isProjectionActive && (
          <div className={SEGMENT_CLASS}>
            <button
              type="button"
              aria-pressed={inflationAdjustMode === 'NOMINAL'}
              onClick={() => onInflationAdjustModeChange?.('NOMINAL')}
              className={`${SEGMENT_BUTTON_CLASS} ${
                inflationAdjustMode === 'NOMINAL'
                  ? 'bg-zinc-800 text-zinc-200 font-bold border border-zinc-700/80 shadow-xs'
                  : 'text-zinc-400 hover:text-zinc-200'
              }`}
            >
              {t('chart.nominalMode')}
            </button>
            <button
              type="button"
              aria-pressed={inflationAdjustMode === 'REAL'}
              onClick={() => onInflationAdjustModeChange?.('REAL')}
              className={`${SEGMENT_BUTTON_CLASS} ${
                inflationAdjustMode === 'REAL'
                  ? 'bg-amber-950 text-amber-300 font-bold border border-amber-800/80 shadow-xs'
                  : 'text-zinc-400 hover:text-zinc-200'
              }`}
              title={t('chart.realModeTitle')}
            >
              {t('chart.realMode')}
            </button>
          </div>
        )}

        <div className={SEGMENT_CLASS}>
          {TIMEFRAMES.map((tf) => {
            const active = timeframe === tf;
            return (
              <button
                key={tf}
                type="button"
                aria-pressed={active}
                onClick={() => onTimeframeChange(tf)}
                className={`${SEGMENT_BUTTON_CLASS} ${
                  active ? 'bg-emerald-400 text-zinc-950 font-bold shadow-xs' : 'text-zinc-400 hover:text-zinc-200'
                }`}
              >
                {tf === '1Y' ? (i18n.language.startsWith('pl') ? '1R' : '1Y') : tf}
              </button>
            );
          })}

          <div className="w-[1px] h-3.5 bg-zinc-700/80 mx-1 select-none" />

          {PROJECTIONS.map((h) => {
            const active = projectionHorizon === h;
            const yrUnit = i18n.language.startsWith('en') ? 'Y' : 'L';
            const label = `+${h.replace('Y', yrUnit)}`;
            return (
              <button
                key={h}
                type="button"
                aria-pressed={active}
                onClick={() => onProjectionHorizonChange(active ? 'OFF' : h)}
                title={active ? t('chart.turnOffProjection') : t('chart.enableProjection', { label })}
                className={`${SEGMENT_BUTTON_CLASS} ${
                  active
                    ? 'bg-sky-500 text-zinc-950 font-bold shadow-xs'
                    : 'text-sky-400/80 hover:text-sky-300 hover:bg-sky-950/40'
                }`}
              >
                {label}
              </button>
            );
          })}
        </div>

        <button
          type="button"
          onClick={onFitContent}
          title={t('chart.fitContent')}
          aria-label={t('chart.fitContent')}
          className={ICON_BUTTON_CLASS}
        >
          <Maximize2 className="w-3.5 h-3.5" />
        </button>

        <button
          type="button"
          onClick={onToggleCollapsed}
          aria-expanded={!isCollapsed}
          title={isCollapsed ? t('chart.expandChart') : t('chart.collapseChart')}
          aria-label={isCollapsed ? t('chart.expandChart') : t('chart.collapseChart')}
          className={ICON_BUTTON_CLASS}
        >
          {isCollapsed ? <ChevronDown className="w-3.5 h-3.5" /> : <ChevronUp className="w-3.5 h-3.5" />}
        </button>
      </div>
    </div>
  );
};
