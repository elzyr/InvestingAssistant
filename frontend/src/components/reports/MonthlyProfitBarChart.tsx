import React, { useMemo, useState } from 'react';
import { useTranslation } from 'react-i18next';
import type { MonthlyReportRecord } from '../../types/reports.types.ts';
import { formatCurrency, formatPercent, normalizeZero, toLocale } from '../../utils/format.ts';
import { Card, CardHeader } from '../common/Card.tsx';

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
    <Card overflowHidden>
      <CardHeader
        title={t('reports.momDynamics')}
        subtitle={t('reports.momDynamicsSubtitle')}
        right={
          <div className="flex flex-wrap items-center gap-4 text-xs font-mono">
            <div className="flex items-center gap-1.5 text-slate-300">
              <span className="w-2.5 h-2.5 rounded-sm bg-emerald-500 inline-block" />
              <span>{t('reports.momGain')}</span>
            </div>
            <div className="flex items-center gap-1.5 text-slate-300">
              <span className="w-2.5 h-2.5 rounded-sm bg-rose-500 inline-block" />
              <span>{t('reports.momLoss')}</span>
            </div>
          </div>
        }
      />

      <div className="p-4 sm:p-5">
        <div className="min-h-7 mb-2 flex items-center">
          {activeRecord ? (
            <div className="bg-chrome border border-slate-700/70 rounded-lg px-3 py-1 text-xs font-mono inline-flex flex-wrap items-center gap-2">
              <span className="font-semibold text-white">
                {activeRecord.monthName} {activeRecord.year}
              </span>
              <span
                className={`font-semibold ${
                  activeRecord.profitNetMom >= 0 ? 'text-emerald-400' : 'text-rose-400'
                }`}
              >
                {formatCurrency(activeRecord.profitNetMom, true, currency, locale)}
              </span>
              <span className="text-slate-400">
                ({formatPercent(activeRecord.returnNetMomPct, true, 2, locale)})
              </span>
            </div>
          ) : (
            <span className="text-xs text-slate-400">
              {t('reports.momDynamicsHint')}
            </span>
          )}
        </div>

        <div className="overflow-x-auto pb-1">
          <div className="relative min-w-[260px] flex items-stretch gap-2 sm:gap-3 px-1">
            <div
              aria-hidden="true"
              data-testid="zero-line"
              className="pointer-events-none absolute inset-x-0 top-19 border-t border-dashed border-slate-700"
            />
            {recordedRecords.map((r) => {
              const val = normalizeZero(r.profitNetMom);
              const isPositive = val >= 0;
              const isSelected = r.monthIndex === selectedMonthIndex;
              const heightPct = Math.max(4, Math.round((Math.abs(val) / maxAbs) * 46));
              const barColor = isSelected
                ? isPositive
                  ? 'bg-emerald-400 ring-1 ring-emerald-200/80'
                  : 'bg-rose-400 ring-1 ring-rose-200/80'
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
                  className="group relative flex-1 min-w-[38px] flex flex-col items-center rounded-lg py-1 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 hover:bg-elevated/40 transition-colors duration-150"
                >
                  <div className="relative h-36 w-full">
                    <div
                      className={`z-10 left-1/2 -translate-x-1/2 w-7 sm:w-10 max-w-full transition-colors duration-150 ${
                        isPositive ? 'rounded-t-sm' : 'rounded-b-sm'
                      } ${barColor} absolute`}
                      style={{
                        height: `${heightPct}%`,
                        ...(isPositive ? { bottom: '50%' } : { top: '50%' }),
                      }}
                    />
                  </div>
                  <span
                    className={`text-xs font-mono mt-1.5 ${
                      isSelected ? 'text-white font-semibold' : 'text-slate-400'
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
    </Card>
  );
};
