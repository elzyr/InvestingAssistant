import { useTranslation } from 'react-i18next';
import { getValueColorClass } from '../../utils/format.ts';
import { InfoTip } from '../common/InfoTip.tsx';
import { StatCard } from '../common/StatCard.tsx';
import type { PortfolioSummary } from '../../types/dashboard.ts';

interface KpiGridProps {
  summary: PortfolioSummary;
}

export const KpiGrid = ({ summary }: KpiGridProps) => {
  const { t } = useTranslation();
  const dailyChangeValue =
    summary.dailyChange ??
    (summary.dailyChangeAmountFormatted.startsWith('-')
      ? -1
      : summary.dailyChangeAmountFormatted.startsWith('+')
      ? 1
      : 0);

  return (
    <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3 items-stretch">
      <StatCard
        label={summary.portfolioValueLabel || t('dashboard.portfolioValue')}
        value={summary.portfolioValueFormatted}
        valueClassName="text-white"
        subValue={
          <span className={getValueColorClass(dailyChangeValue, 0.5)}>
            {summary.dailyChangeAmountFormatted} ({summary.dailyChangePercentFormatted})
          </span>
        }
      />

      <StatCard
        label={t('dashboard.investedCapital')}
        value={summary.totalCostFormatted}
        valueClassName="text-slate-100"
        subValue={t('dashboard.ownContribution')}
      />

      <StatCard
        label={summary.profitLabel}
        value={summary.totalProfitAmountFormatted}
        valueClassName={summary.totalProfitAmountFormatted.startsWith('-') ? 'text-rose-400' : 'text-emerald-400'}
        tip={
          <InfoTip label={summary.profitLabel} align="right" buttonClassName="p-0.5">
            {t('dashboard.tips.netProfit')}
          </InfoTip>
        }
        subValue={
          <>
            <span>{summary.totalProfitPercentFormatted}</span>
            {summary.taxNoteFormatted && (
              <>
                {' · '}
                <span className="text-amber-300 whitespace-nowrap">{summary.taxNoteFormatted}</span>
              </>
            )}
          </>
        }
      />

      <StatCard
        label={t('dashboard.realProfitVsCpi')}
        value={summary.realProfitAmountFormatted}
        valueClassName={summary.realProfitAmountFormatted.startsWith('-') ? 'text-rose-400' : 'text-emerald-300'}
        tip={
          <InfoTip label={t('dashboard.realProfitVsCpi')} align="right" buttonClassName="p-0.5">
            {t('dashboard.tips.realProfit')}
          </InfoTip>
        }
        subValue={summary.realProfitPercentFormatted}
      />
    </div>
  );
};
