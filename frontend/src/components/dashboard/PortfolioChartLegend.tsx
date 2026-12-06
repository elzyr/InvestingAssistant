import React from 'react';
import { useTranslation } from 'react-i18next';
import type { ChartMetricMode, ProfitContributor } from '../../types/dashboard.ts';
import { formatNumberWithSpaces } from '../../utils/format.ts';
import { CONTRIBUTOR_COLORS } from './portfolioChartSeriesSync.ts';

interface PortfolioChartLegendProps {
  baseCurrency: string;
  metricMode: ChartMetricMode;
  showAttribution: boolean;
  isProjectionActive: boolean;
  targetGoal: number | null;
  contributors?: ProfitContributor[];
}

export const PortfolioChartLegend: React.FC<PortfolioChartLegendProps> = ({
  baseCurrency,
  metricMode,
  showAttribution,
  isProjectionActive,
  targetGoal,
  contributors,
}) => {
  const { t } = useTranslation();

  return (
    <div className="pointer-events-none absolute left-2 top-1 z-10 flex max-w-[70%] flex-wrap items-center gap-x-3 gap-y-0.5 rounded bg-[#10121a]/70 px-1.5 py-0.5 text-[10px] text-zinc-400 font-mono">
        {showAttribution ? (
          <>
            <div className="flex items-center gap-1.5">
              <span className="w-2.5 h-0.5 bg-emerald-400 inline-block rounded-full"></span>
              <span>{t('chart.totalProfitSeries')}</span>
            </div>
            {contributors?.map((c, idx) => (
              <div key={c.key} className="flex items-center gap-1.5">
                <span
                  className="w-2 h-2 rounded-full inline-block"
                  style={{ backgroundColor: CONTRIBUTOR_COLORS[idx % CONTRIBUTOR_COLORS.length] }}
                ></span>
                <span>{c.label}</span>
              </div>
            ))}
          </>
        ) : (
          <div className="flex items-center gap-1.5">
            <span className="w-2.5 h-0.5 bg-emerald-400 inline-block rounded-full"></span>
            <span>{t('chart.valuationHistory')}</span>
          </div>
        )}

        {isProjectionActive && (
          <>
            <div className="flex items-center gap-1.5">
              <span className="w-2.5 h-0.5 bg-sky-400 inline-block rounded-full"></span>
              <span>{t('chart.medianP50')}</span>
            </div>
            <div className="flex items-center gap-1.5">
              <span className="w-2.5 h-0.5 border-b border-sky-400 border-dotted inline-block"></span>
              <span>{t('chart.bandP10P90')}</span>
            </div>
          </>
        )}

        {metricMode === 'PLN' && !showAttribution && (
          <div className="flex items-center gap-1.5">
            <span className="w-2.5 h-0.5 border-b border-zinc-400 border-dashed inline-block"></span>
            <span>{isProjectionActive ? t('chart.contributionWithDca') : t('chart.contributionCapital')}</span>
          </div>
        )}

        {targetGoal != null && targetGoal > 0 && metricMode === 'PLN' && !showAttribution && (
          <div className="flex items-center gap-1.5">
            <span className="w-2.5 h-0.5 border-b border-purple-400 border-dashed inline-block"></span>
            <span className="text-purple-300 font-medium">
              {t('chart.targetGoalLabel', {
                val: formatNumberWithSpaces(targetGoal / 1000),
                currency: baseCurrency,
              })}
            </span>
          </div>
        )}
    </div>
  );
};
