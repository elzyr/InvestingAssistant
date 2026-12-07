import React from 'react';
import { useTranslation } from 'react-i18next';
import type { ChartMetricMode, ChartPoint } from '../../types/dashboard.ts';
import {
  formatNumberWithSpaces,
  formatSignedFixedPercent,
  formatSignedNumberWithSpaces,
  toLocale,
} from '../../utils/format.ts';
import {
  CONTRIBUTOR_COLORS,
  formatChartPrice,
  formatContributorValue,
} from './portfolioChartSeriesSync.ts';

interface PortfolioChartTooltipProps {
  point: ChartPoint;
  baseCurrency: string;
  metricMode: ChartMetricMode;
  showAttribution: boolean;
}

export const PortfolioChartTooltip: React.FC<PortfolioChartTooltipProps> = ({
  point,
  baseCurrency,
  metricMode,
  showAttribution,
}) => {
  const { t, i18n } = useTranslation();
  const locale = toLocale(i18n.language);

  return (
    <div className="absolute top-2 left-2 z-30 pointer-events-none bg-chrome/95 border border-slate-700/80 rounded-lg p-3 shadow-xl text-xs font-mono min-w-[236px]">
      <div className="flex items-center justify-between gap-3 border-b border-slate-800 pb-1.5 mb-2 text-slate-200">
        <span className="font-semibold text-sky-400">
          {point.isFuture ? `${t('chart.projection')} ` : ''}{point.dateLabel}
        </span>
        {point.isFuture && (
          <span className="text-[11px] text-slate-400">Monte Carlo</span>
        )}
      </div>

      <div className="space-y-1 text-xs">
        <div className="flex justify-between items-center gap-3 text-white">
          <span className="text-slate-400">
            {point.isFuture ? t('chart.medianLabel') : t('chart.portfolioValuation')}
          </span>
          <span className="font-semibold text-sky-300">
            {formatChartPrice(
              metricMode === 'PLN' ? point.valuation : point.returnPct,
              metricMode,
              false,
              baseCurrency,
              locale
            )}
          </span>
        </div>

        <div className="flex justify-between items-center gap-3 text-slate-400">
          <span>{t('chart.ownContributionDca')}</span>
          <span className="font-mono text-slate-200">
            {formatNumberWithSpaces(point.cost)} {baseCurrency}
          </span>
        </div>

        <div className="flex justify-between items-center gap-3 pt-1.5 border-t border-slate-800/80">
          <span className="text-slate-400">{t('chart.netProfitLabel')}</span>
          <span
            className={`font-semibold ${
              point.profit >= 0 ? 'text-emerald-400' : 'text-rose-400'
            }`}
          >
            {formatSignedNumberWithSpaces(point.profit)} {baseCurrency} (
            {formatSignedFixedPercent(point.returnPct, 2, true, locale)})
          </span>
        </div>

        {showAttribution && !point.isFuture && point.contributors && point.contributors.length > 0 && (
          <div className="pt-1.5 mt-1 border-t border-slate-800/80 space-y-1 text-[11px]">
            <div className="text-[11px] text-slate-400 font-medium pb-0.5 border-b border-slate-800/60">
              {t('chart.profitAttributionBreakdown')}
            </div>
            {point.contributors
              .map((c, originalIdx) => ({ c, originalIdx }))
              .sort((a, b) => b.c.profit - a.c.profit)
              .map(({ c, originalIdx }) => {
                const color = CONTRIBUTOR_COLORS[originalIdx % CONTRIBUTOR_COLORS.length];
                return (
                  <div key={c.key} className="flex justify-between items-center gap-2">
                    <div className="flex items-center gap-1.5 min-w-0">
                      <span className="w-1.5 h-1.5 rounded-full shrink-0" style={{ backgroundColor: color }} />
                      <span className="truncate text-slate-200">{c.label}</span>
                    </div>
                    <div className="flex items-center gap-1 font-mono shrink-0">
                      <span className={c.profit >= 0 ? 'text-emerald-400' : 'text-rose-400'}>
                        {formatContributorValue(c, metricMode, baseCurrency, locale)}
                      </span>
                      <span className="text-slate-400">
                        ({formatSignedFixedPercent(c.sharePct, 1, true, locale)})
                      </span>
                    </div>
                  </div>
                );
              })}
          </div>
        )}

        {point.isFuture && (
          <div className="pt-1.5 mt-1 border-t border-slate-800/80 space-y-1 text-[11px]">
            <div className="flex justify-between text-sky-300/90">
              <span>{t('chart.bullMarket')}</span>
              <span className="font-mono font-medium">
                {formatChartPrice(
                  metricMode === 'PLN' ? (point.netP90 ?? 0) : (point.returnP90 ?? point.returnPct),
                  metricMode,
                  false,
                  baseCurrency,
                  locale
                )}
              </span>
            </div>
            <div className="flex justify-between text-sky-400/80">
              <span>{t('chart.bearMarket')}</span>
              <span className="font-mono font-medium">
                {formatChartPrice(
                  metricMode === 'PLN' ? (point.netP10 ?? 0) : (point.returnP10 ?? point.returnPct),
                  metricMode,
                  false,
                  baseCurrency,
                  locale
                )}
              </span>
            </div>
          </div>
        )}
      </div>
    </div>
  );
};
