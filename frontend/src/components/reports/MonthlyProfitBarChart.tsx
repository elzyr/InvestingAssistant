import React, { useMemo, useState } from 'react';
import { useTranslation } from 'react-i18next';
import type { MonthlyReportRecord } from '../../types/reports.types.ts';
import { formatCurrency, formatPercent, normalizeZero, toLocale } from '../../utils/format.ts';

interface MonthlyProfitBarChartProps {
  records: MonthlyReportRecord[];
  baseCurrency?: string;
  onSelectMonth?: (monthIndex: number) => void;
  selectedMonthIndex?: number;
}

export const MonthlyProfitBarChart: React.FC<MonthlyProfitBarChartProps> = ({
  records,
  baseCurrency,
  onSelectMonth,
  selectedMonthIndex,
}) => {
  const { t, i18n } = useTranslation();
  const locale = toLocale(i18n.language);
  const [activeMonthIndex, setActiveMonthIndex] = useState<number | null>(null);

  const recordedRecords = useMemo(
    () => records.filter((r) => r.status === 'RECORDED'),
    [records]
  );

  if (recordedRecords.length === 0) return null;

  const currency = baseCurrency || recordedRecords[0]?.baseCurrency || 'PLN';
  const maxAbs = Math.max(
    1,
    ...recordedRecords.map((r) => Math.abs(normalizeZero(r.profitNetMom)))
  );
  const activeRecord =
    recordedRecords.find((r) => r.monthIndex === activeMonthIndex) ?? null;

  return (
    <div className="bg-zinc-900/50 border border-zinc-800/80 rounded-xl p-4 sm:p-5">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2 mb-4">
        <div>
          <span className="text-xs font-semibold text-zinc-400 uppercase tracking-wider">
            {t('reports.momDynamics')}
          </span>
          <h3 className="text-sm font-medium text-zinc-200 mt-0.5">
            {t('reports.momDynamicsSubtitle')}
          </h3>
        </div>
        <div className="flex flex-wrap items-center gap-4 text-xs font-mono">
          <div className="flex items-center gap-1.5 text-zinc-400">
            <span className="w-2.5 h-2.5 rounded-sm bg-emerald-500 inline-block" />
            <span>{t('reports.momGain')}</span>
          </div>
          <div className="flex items-center gap-1.5 text-zinc-400">
            <span className="w-2.5 h-2.5 rounded-sm bg-rose-500 inline-block" />
            <span>{t('reports.momLoss')}</span>
          </div>
        </div>
      </div>

      <div className="min-h-[28px] mb-2 flex items-center">
        {activeRecord ? (
          <div className="bg-zinc-950/90 border border-zinc-700/80 rounded-lg px-3 py-1 text-xs font-mono inline-flex flex-wrap items-center gap-2">
            <span className="font-semibold text-white">
              {activeRecord.monthName} {activeRecord.year}:
            </span>
            <span
              className={`font-bold ${
                activeRecord.profitNetMom >= 0 ? 'text-emerald-400' : 'text-rose-400'
              }`}
            >
              {formatCurrency(activeRecord.profitNetMom, true, currency, locale)}
            </span>
            <span className="text-zinc-400">
              ({formatPercent(activeRecord.returnNetMomPct, true, 2, locale)})
            </span>
          </div>
        ) : (
          <span className="text-[11px] font-mono text-zinc-400">
            {t('reports.annualSummarySubtitle')}
          </span>
        )}
      </div>

      <div className="overflow-x-auto pb-1">
        <div className="relative min-w-[260px] flex items-stretch gap-2 sm:gap-3 px-1">
          <div
            aria-hidden="true"
            data-testid="zero-line"
            className="pointer-events-none absolute inset-x-0 top-[4.75rem] border-t border-dashed border-zinc-700/80"
          />
          {recordedRecords.map((r) => {
            const val = normalizeZero(r.profitNetMom);
            const isPositive = val >= 0;
            const isSelected = r.monthIndex === selectedMonthIndex;
            const heightPct = Math.max(4, Math.round((Math.abs(val) / maxAbs) * 46));
            const barColor = isSelected
              ? isPositive
                ? 'bg-sky-400 group-hover:bg-sky-300'
                : 'bg-rose-400 group-hover:bg-rose-300'
              : isPositive
              ? 'bg-emerald-500 group-hover:bg-emerald-400'
              : 'bg-rose-500 group-hover:bg-rose-400';

            return (
              <button
                key={r.monthIndex}
                type="button"
                aria-pressed={isSelected}
                aria-label={`${r.monthName} ${r.year}: ${formatCurrency(val, true, currency, locale)}`}
                onClick={() => onSelectMonth?.(r.monthIndex)}
                onMouseEnter={() => setActiveMonthIndex(r.monthIndex)}
                onMouseLeave={() => setActiveMonthIndex(null)}
                onFocus={() => setActiveMonthIndex(r.monthIndex)}
                onBlur={() => setActiveMonthIndex(null)}
                className="group relative flex-1 min-w-[38px] flex flex-col items-center rounded-lg py-1 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 hover:bg-zinc-800/30 transition"
              >
                <div className="relative h-36 w-full">
                  <div
                    className={`absolute left-1/2 -translate-x-1/2 w-7 sm:w-10 max-w-full transition-all ${
                      isPositive ? 'rounded-t-sm' : 'rounded-b-sm'
                    } ${barColor}`}
                    style={{
                      height: `${heightPct}%`,
                      ...(isPositive ? { bottom: '50%' } : { top: '50%' }),
                    }}
                  />
                </div>
                <span
                  className={`text-[11px] font-mono mt-1 ${
                    isSelected ? 'text-sky-300 font-bold' : 'text-zinc-300'
                  }`}
                >
                  {r.shortName}
                </span>
              </button>
            );
          })}
        </div>
      </div>
    </div>
  );
};
