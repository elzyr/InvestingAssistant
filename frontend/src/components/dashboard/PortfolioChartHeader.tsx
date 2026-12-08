import React from 'react';
import { useTranslation } from 'react-i18next';
import { Layers, Maximize2 } from 'lucide-react';
import { InfoTip } from '../common/InfoTip.tsx';
import { SegmentedControl } from '../common/SegmentedControl.tsx';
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
  toLocale,
} from '../../utils/format.ts';
import { formatTimeframeLabel } from '../../utils/domain/dates.ts';
import type { PortfolioChartState } from './usePortfolioChart.ts';

const TIMEFRAMES: TimeframeOption[] = ['1M', '3M', 'YTD', '1Y', 'MAX'];
const PROJECTIONS: ProjectionHorizonOption[] = ['3Y', '5Y', '10Y', '20Y'];

const ICON_BUTTON_CLASS =
  'h-8 w-8 inline-flex items-center justify-center rounded-lg bg-chrome border border-slate-700/60 text-slate-400 hover:text-white focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 transition-colors duration-150 cursor-pointer';

const signTone = (value: number) => (value >= 0 ? 'text-emerald-400' : 'text-rose-400');

interface CurrentValueProps {
  point: ChartPoint;
  metricMode: ChartMetricMode;
  baseCurrency: string;
}

const CurrentValue: React.FC<CurrentValueProps> = ({ point, metricMode, baseCurrency }) => {
  const { t, i18n } = useTranslation();
  const locale = toLocale(i18n.language);
  const profitText = `${formatSignedNumberWithSpaces(point.profit)} ${baseCurrency}`;
  const returnText = formatSignedFixedPercent(point.returnPct, 2, true, locale);
  const isPercent = metricMode === 'PERCENT';

  return (
    <div className="flex flex-wrap items-baseline gap-2">
      <span className="text-xs text-slate-400">
        {isPercent ? t('chart.currentReturn') : t('chart.currentValuation')}
      </span>
      <span
        className={`text-base font-semibold font-mono ${
          isPercent ? signTone(point.returnPct) : 'text-white'
        }`}
      >
        {isPercent ? returnText : `${formatNumberWithSpaces(point.valuation)} ${baseCurrency}`}
      </span>
      <span
        className={`text-xs font-mono ${
          isPercent ? 'font-medium text-slate-400' : `font-medium ${signTone(point.profit)}`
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

  const metaParts: string[] = [
    taxMode === 'NETTO' ? t('chart.taxNettoBadge') : t('chart.taxBruttoBadge'),
  ];
  if (inflationAdjustMode === 'REAL' && isProjectionActive) metaParts.push(t('chart.realBadge'));
  if (isProjectionActive) {
    metaParts.push(t('chart.projectionHorizonBadge', { years: horizon.replace('Y', '') }));
  }

  return (
    <div className="px-4 py-3.5 flex flex-col gap-3 border-b border-slate-800/90">
      <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-2">
        <div className="min-w-0 flex flex-wrap items-center gap-2.5">
          <h2 className="text-sm font-semibold text-white shrink-0">
            {isProjectionActive ? t('chart.titleProjection') : t('chart.titleHistory')}
          </h2>
          <span className="text-xs font-mono text-slate-400">
            {metaParts.join(' · ')}
          </span>
          {targetGoal != null && targetGoal > 0 && isProjectionActive && goalProb !== undefined && (
            <span
              className={`text-xs font-mono font-medium ${
                goalProb >= 70
                  ? 'text-emerald-400'
                  : goalProb >= 40
                  ? 'text-amber-300'
                  : 'text-rose-400'
              }`}
            >
              · {t('chart.targetGoalBadge', { val: formatNumberWithSpaces(targetGoal / 1000) })}{' '}
              {t('chart.targetGoalChance', { prob: goalProb })}
            </span>
          )}
          {isProjectionActive && (
            <InfoTip label={t('chart.equityParams')} buttonClassName="p-0.5 text-slate-400 hover:text-white">
              <div className="flex flex-col gap-1.5 font-mono">
                <span className="font-semibold text-white border-b border-slate-800 pb-1">
                  {t('chart.equityParams')}
                </span>
                <div className="flex justify-between">
                  <span className="text-slate-400">{t('chart.weightedTer')}</span>
                  <span className="font-semibold text-sky-300">
                    {weightedTer != null ? `${weightedTer.toFixed(2)}%` : '—'}
                  </span>
                </div>
                <div className="flex justify-between pt-1 border-t border-slate-800">
                  <span className="text-slate-400">{t('chart.volatility')}</span>
                  <span className="font-semibold text-emerald-300">
                    {diversifiedVol != null ? `${diversifiedVol.toFixed(1)}%` : '—'}
                  </span>
                </div>
                <span className="text-xs text-slate-400 mt-0.5 leading-snug font-sans">
                  {t('chart.equityParamsHelp')}
                </span>
              </div>
            </InfoTip>
          )}
        </div>

        {latestHistoricalPoint && (
          <div className="shrink-0">
            <CurrentValue point={latestHistoricalPoint} metricMode={metricMode} baseCurrency={baseCurrency} />
          </div>
        )}
      </div>

      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-2">
          <SegmentedControl
            value={metricMode}
            onChange={onMetricModeChange}
            tone="neutral"
            size="sm"
            className="font-mono"
            options={[
              { value: 'PLN', label: baseCurrency },
              { value: 'PERCENT', label: t('chart.metricReturn') },
            ]}
          />

          <button
            type="button"
            aria-pressed={showAttribution}
            onClick={onToggleAttribution}
            title={t('chart.profitAttributionTitle')}
            className={`h-8 px-2.5 rounded-lg border text-xs font-mono font-medium transition-colors duration-150 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 flex items-center gap-1.5 ${
              showAttribution
                ? 'bg-elevated border-emerald-500/50 text-emerald-300'
                : 'bg-chrome border-slate-700/60 text-slate-400 hover:text-white'
            }`}
          >
            <Layers className="w-3.5 h-3.5" strokeWidth={1.6} />
            <span>{t('chart.profitAttribution')}</span>
          </button>

          {isProjectionActive && (
            <SegmentedControl<InflationAdjustMode>
              value={inflationAdjustMode}
              onChange={onInflationAdjustModeChange}
              size="sm"
              className="font-mono"
              options={[
                { value: 'NOMINAL', label: t('chart.nominalMode') },
                {
                  value: 'REAL',
                  label: t('chart.realMode'),
                  title: t('chart.realModeTitle'),
                  activeClassName: 'bg-amber-500/20 text-amber-300 border border-amber-500/40 font-semibold',
                },
              ]}
            />
          )}
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <SegmentedControl
            value={timeframe}
            onChange={onTimeframeChange}
            tone="emerald"
            size="sm"
            className="font-mono"
            options={TIMEFRAMES.map((tf) => ({
              value: tf,
              label: formatTimeframeLabel(tf, i18n.language),
            }))}
          />

          <div
            role="group"
            className="inline-flex flex-wrap items-center rounded-lg bg-chrome border border-slate-700/60 p-1 gap-0.5 font-mono"
          >
            {PROJECTIONS.map((h) => {
              const active = horizon === h;
              const label = `+${h.replace('Y', i18n.language.startsWith('en') ? 'Y' : 'L')}`;
              return (
                <button
                  key={h}
                  type="button"
                  aria-pressed={active}
                  onClick={() => onHorizonChange(active ? 'OFF' : h)}
                  title={active ? t('chart.turnOffProjection') : t('chart.enableProjection', { label })}
                  className={`px-2 py-1 rounded-md text-xs font-medium whitespace-nowrap cursor-pointer transition-colors duration-150 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 ${
                    active
                      ? 'bg-sky-500 text-slate-950 font-semibold'
                      : 'text-slate-300 hover:text-white'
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
            <Maximize2 className="w-3.5 h-3.5" strokeWidth={1.6} />
          </button>
        </div>
      </div>
    </div>
  );
};
