import React from 'react';
import { useTranslation } from 'react-i18next';
import type { ChartMetricMode, ChartPoint } from '../../types/dashboard.ts';
import {
  formatSignedFixedPercent,
  formatSignedNumberWithSpaces,
  toLocale,
} from '../../utils/format.ts';
import {
  CONTRIBUTOR_COLORS,
  formatChartPrice,
  formatContributorValue,
} from './portfolioChartSeriesSync.ts';

interface PortfolioChartAttributionProps {
  activePoint: ChartPoint;
  baseCurrency: string;
  metricMode: ChartMetricMode;
}

export const PortfolioChartAttribution: React.FC<PortfolioChartAttributionProps> = ({
  activePoint,
  baseCurrency,
  metricMode,
}) => {
  const { t, i18n } = useTranslation();
  const locale = toLocale(i18n.language);
  const contribs = activePoint.contributors || [];
  if (contribs.length === 0) return null;

  return (
    <div className="px-4 py-2.5 bg-chrome/70 border-b border-slate-800/90 text-xs font-mono">
      <div className="flex items-center justify-between text-xs mb-2">
        <span className="text-slate-400 font-sans font-medium">
          {t('chart.profitAttributionBreakdown')} ({activePoint.dateLabel})
        </span>
        <span className={`font-semibold ${activePoint.profit >= 0 ? 'text-emerald-400' : 'text-rose-400'}`}>
          {formatChartPrice(
            metricMode === 'PLN' ? activePoint.profit : activePoint.returnPct,
            metricMode,
            true,
            baseCurrency,
            locale
          )}
        </span>
      </div>

      <div className="h-1.5 w-full rounded-full overflow-hidden flex bg-elevated mb-2">
        {contribs.map((c, idx) => {
          const width = c.sharePct === 0 ? 0 : Math.min(100, Math.max(2, Math.abs(c.sharePct)));
          const color = CONTRIBUTOR_COLORS[idx % CONTRIBUTOR_COLORS.length];
          return (
            <div
              key={c.key}
              style={{ width: `${width}%`, backgroundColor: color }}
              title={`${c.label}: ${formatSignedNumberWithSpaces(c.profit)} ${baseCurrency} (${formatSignedFixedPercent(c.sharePct, 1, true, locale)})`}
              className="h-full"
            />
          );
        })}
      </div>

      <div className="flex flex-wrap items-center gap-2">
        {contribs.map((c, idx) => {
          const color = CONTRIBUTOR_COLORS[idx % CONTRIBUTOR_COLORS.length];
          return (
            <div
              key={c.key}
              className="inline-flex items-center gap-1.5 text-xs text-slate-200"
            >
              <span className="w-2 h-2 rounded-full shrink-0" style={{ backgroundColor: color }} />
              <span className="font-medium">{c.label}</span>
              <span className={c.profit >= 0 ? 'text-emerald-400' : 'text-rose-400'}>
                {formatContributorValue(c, metricMode, baseCurrency, locale)}
              </span>
              <span className="text-slate-400">
                ({formatSignedFixedPercent(c.sharePct, 1, true, locale)})
              </span>
            </div>
          );
        })}
      </div>
    </div>
  );
};
