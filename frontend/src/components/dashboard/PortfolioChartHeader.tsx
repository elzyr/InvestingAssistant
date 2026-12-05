import React from 'react';
import { useTranslation } from 'react-i18next';
import { ChevronDown, ChevronUp, Info, Layers, LineChart, Maximize2, Sparkles, Target } from 'lucide-react';
import type {
  ChartMetricMode,
  ChartPoint,
  InflationAdjustMode,
  ProjectionConfig,
  ProjectionHorizonOption,
  TaxMode,
  TimeframeOption,
} from '../../types/dashboard.ts';
import {
  formatNumberWithSpaces,
  formatSignedFixedPercent,
  formatSignedNumberWithSpaces,
} from '../../utils/format.ts';
import type { PortfolioChartState } from './usePortfolioChart.ts';

const TIMEFRAMES: TimeframeOption[] = ['1M', '3M', 'YTD', '1Y', 'MAX'];
const PROJECTIONS: ProjectionHorizonOption[] = ['3Y', '5Y', '10Y', '20Y'];

const SEGMENT_CLASS = 'flex items-center bg-panel border border-zinc-800 rounded-lg p-0.5 text-xs font-mono';
const SEGMENT_BUTTON_CLASS = 'px-2 py-0.5 rounded-md text-[11px] font-medium transition cursor-pointer';
const ICON_BUTTON_CLASS =
  'p-1 rounded-lg bg-zinc-900 border border-zinc-800 text-zinc-400 hover:text-zinc-200 transition cursor-pointer';

const INFLATION_MODES: {
  mode: InflationAdjustMode;
  labelKey: string;
  titleKey?: string;
  activeClass: string;
}[] = [
  {
    mode: 'NOMINAL',
    labelKey: 'chart.nominalMode',
    activeClass: 'bg-zinc-800 text-zinc-200 font-bold border border-zinc-700/80 shadow-xs',
  },
  {
    mode: 'REAL',
    labelKey: 'chart.realMode',
    titleKey: 'chart.realModeTitle',
    activeClass: 'bg-amber-950 text-amber-300 font-bold border border-amber-800/80 shadow-xs',
  },
];

interface SegmentButtonProps {
  active: boolean;
  activeClass: string;
  inactiveClass?: string;
  onClick: () => void;
  title?: string;
  children: React.ReactNode;
}

const SegmentButton: React.FC<SegmentButtonProps> = ({
  active,
  activeClass,
  inactiveClass = 'text-zinc-400 hover:text-zinc-200',
  onClick,
  title,
  children,
}) => (
  <button
    type="button"
    aria-pressed={active}
    onClick={onClick}
    title={title}
    className={`${SEGMENT_BUTTON_CLASS} ${active ? activeClass : inactiveClass}`}
  >
    {children}
  </button>
);

const signTone = (value: number) => (value >= 0 ? 'text-emerald-400' : 'text-rose-400');

interface CurrentValueProps {
  point: ChartPoint;
  metricMode: ChartMetricMode;
  baseCurrency: string;
}

const CurrentValue: React.FC<CurrentValueProps> = ({ point, metricMode, baseCurrency }) => {
  const { t } = useTranslation();
  const profitText = `${formatSignedNumberWithSpaces(point.profit)} ${baseCurrency}`;
  const returnText = formatSignedFixedPercent(point.returnPct, 2);
  const isPercent = metricMode === 'PERCENT';

  return (
    <div className="flex items-baseline gap-1.5 shrink-0">
      <span className="text-[10px] font-mono uppercase text-zinc-400 font-medium">
        {isPercent ? t('chart.currentReturn') : t('chart.currentValuation')}
      </span>
      <span
        className={`text-base font-bold font-mono ${
          isPercent ? signTone(point.returnPct) : 'text-white'
        }`}
      >
        {isPercent ? returnText : `${formatNumberWithSpaces(point.valuation)} ${baseCurrency}`}
      </span>
      <span
        className={`text-xs font-mono ${
          isPercent ? 'font-medium text-zinc-400' : `font-semibold ${signTone(point.profit)}`
        }`}
      >
        {isPercent ? `(${profitText})` : `${profitText} (${returnText})`}
      </span>
    </div>
  );
};

interface PortfolioChartHeaderProps {
  baseCurrency: string;
  taxMode: TaxMode;
  metricMode: ChartMetricMode;
  onMetricModeChange: (mode: ChartMetricMode) => void;
  timeframe: TimeframeOption;
  onTimeframeChange: (tf: TimeframeOption) => void;
  projection: ProjectionConfig;
  chart: PortfolioChartState;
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
  projection,
  chart,
  showAttribution,
  onToggleAttribution,
  onFitContent,
  isCollapsed,
  onToggleCollapsed,
}) => {
  const { t, i18n } = useTranslation();
  const {
    horizon,
    onHorizonChange,
    inflationAdjustMode,
    onInflationAdjustModeChange,
    targetGoal,
    empiricalStats,
  } = projection;
  const { isProjectionActive, goalProb, latestHistoricalPoint } = chart;
  const weightedTer = empiricalStats?.terPct;
  const diversifiedVol = empiricalStats?.volatilityPct;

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
              {t('chart.projectionHorizonBadge', { years: horizon.replace('Y', '') })}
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
            <CurrentValue point={latestHistoricalPoint} metricMode={metricMode} baseCurrency={baseCurrency} />
          )}
        </div>
      </div>

      <div className="flex flex-wrap items-center gap-2 self-start md:self-auto">
        <div className={SEGMENT_CLASS}>
          {(['PLN', 'PERCENT'] as const).map((mode) => (
            <SegmentButton
              key={mode}
              active={metricMode === mode}
              activeClass="bg-zinc-800 text-emerald-400 font-bold border border-zinc-700/80 shadow-xs"
              onClick={() => onMetricModeChange(mode)}
            >
              {mode === 'PLN' ? baseCurrency : t('chart.metricReturn')}
            </SegmentButton>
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
              : 'bg-panel border-zinc-800 text-zinc-400 hover:text-zinc-200'
          }`}
        >
          <Layers className="w-3.5 h-3.5" />
          <span>{t('chart.profitAttribution')}</span>
        </button>

        {isProjectionActive && (
          <div className={SEGMENT_CLASS}>
            {INFLATION_MODES.map(({ mode, labelKey, titleKey, activeClass }) => (
              <SegmentButton
                key={mode}
                active={inflationAdjustMode === mode}
                activeClass={activeClass}
                onClick={() => onInflationAdjustModeChange(mode)}
                title={titleKey && t(titleKey)}
              >
                {t(labelKey)}
              </SegmentButton>
            ))}
          </div>
        )}

        <div className={SEGMENT_CLASS}>
          {TIMEFRAMES.map((tf) => (
            <SegmentButton
              key={tf}
              active={timeframe === tf}
              activeClass="bg-emerald-400 text-zinc-950 font-bold shadow-xs"
              onClick={() => onTimeframeChange(tf)}
            >
              {tf === '1Y' ? (i18n.language.startsWith('pl') ? '1R' : '1Y') : tf}
            </SegmentButton>
          ))}

          <div className="w-[1px] h-3.5 bg-zinc-700/80 mx-1 select-none" />

          {PROJECTIONS.map((h) => {
            const active = horizon === h;
            const label = `+${h.replace('Y', i18n.language.startsWith('en') ? 'Y' : 'L')}`;
            return (
              <SegmentButton
                key={h}
                active={active}
                activeClass="bg-sky-500 text-zinc-950 font-bold shadow-xs"
                inactiveClass="text-sky-400/80 hover:text-sky-300 hover:bg-sky-950/40"
                onClick={() => onHorizonChange(active ? 'OFF' : h)}
                title={active ? t('chart.turnOffProjection') : t('chart.enableProjection', { label })}
              >
                {label}
              </SegmentButton>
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
