import React from 'react';
import { useTranslation } from 'react-i18next';
import type { AnnualSummaryData } from '../../types/reports.types.ts';
import {
  formatCurrency,
  formatPercent,
  getValueColorClass,
} from '../../utils/reportsFormatters.ts';
import { ArrowUpRight, ArrowDownRight, Clock } from 'lucide-react';

interface AnnualSummaryTableProps {
  summary: AnnualSummaryData;
  onSelectMonth?: (monthIndex: number) => void;
  selectedMonthIndex?: number;
}

export const AnnualSummaryTable: React.FC<AnnualSummaryTableProps> = ({
  summary,
  onSelectMonth,
  selectedMonthIndex,
}) => {
  const { t, i18n } = useTranslation();
  const locale = i18n.language.startsWith('en') ? 'en-US' : 'pl-PL';
  const recordedRecords = summary.records.filter((r) => r.status === 'RECORDED');
  const latestRecordedMonth =
    recordedRecords.length > 0
      ? recordedRecords[recordedRecords.length - 1].monthName
      : '';
  const ytdLabel = latestRecordedMonth
    ? t('reports.ytdSummaryWithMonth', { month: latestRecordedMonth })
    : t('reports.ytdSummary');

  return (
    <div className="bg-zinc-900/50 border border-zinc-800/80 rounded-xl overflow-hidden">
      <div className="p-4 sm:p-5 border-b border-zinc-800/80 flex flex-col sm:flex-row sm:items-center justify-between gap-2">
        <div>
          <h3 className="text-sm font-semibold text-zinc-100 tracking-tight">
            {t('reports.annualSummaryTitle', { year: summary.year })}
          </h3>
          <p className="text-xs text-zinc-400 mt-0.5">
            {t('reports.annualSummarySubtitle')}
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2 self-start sm:self-auto">
          {summary.ytdTwr != null && (
            <div className="text-xs font-mono text-zinc-400 bg-zinc-800/40 px-3 py-1.5 rounded-lg border border-zinc-700/40">
              TWR YTD:{' '}
              <span className={`font-semibold ${getValueColorClass(summary.ytdTwr)}`}>
                {formatPercent(summary.ytdTwr, true, 2, locale)}
              </span>
            </div>
          )}
          <div className="text-xs font-mono text-zinc-400 bg-zinc-800/40 px-3 py-1.5 rounded-lg border border-zinc-700/40">
            {t('reports.avgCpi')} <span className="text-zinc-200 font-semibold">{summary.avgCpi != null ? `${summary.avgCpi.toFixed(1)}%` : '—'}</span>
          </div>
        </div>
      </div>

      <div className="overflow-x-auto">
        <table className="w-full text-xs text-left">
          <thead className="bg-[#0e0f15] text-zinc-400 font-semibold uppercase tracking-wider text-[11px] border-b border-zinc-800/80">
            <tr>
              <th className="py-2.5 px-3 whitespace-nowrap">{t('reports.month')}</th>
              <th className="py-2.5 px-3 text-right whitespace-nowrap">{t('reports.portfolioValue')}</th>
              <th className="py-2.5 px-3 text-right whitespace-nowrap">{t('reports.grossProfit')}</th>
              <th className="py-2.5 px-3 text-right whitespace-nowrap">{t('reports.grossReturn')}</th>
              <th className="py-2.5 px-3 text-right whitespace-nowrap">{t('reports.netProfit')}</th>
              <th className="py-2.5 px-3 text-right whitespace-nowrap">{t('reports.netReturn')}</th>
              <th className="py-2.5 px-3 text-right whitespace-nowrap">{t('reports.cpi')}</th>
              <th className="py-2.5 px-3 text-right whitespace-nowrap">{t('reports.realProfit')}</th>
              <th className="py-2.5 px-3 text-right whitespace-nowrap">{t('reports.action')}</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-zinc-800/50 font-mono">
            {summary.records.map((r) => {
              const isNonRecorded = r.status === 'FUTURE' || r.status === 'BEFORE_PORTFOLIO';
              const isSelected = selectedMonthIndex === r.monthIndex;

              if (isNonRecorded) {
                return (
                  <tr
                    key={r.monthIndex}
                    className="opacity-40 hover:opacity-60 transition text-zinc-500"
                  >
                    <td className="py-2.5 px-3 font-sans font-medium text-zinc-400 whitespace-nowrap">
                      {r.monthName}
                    </td>
                    <td className="py-2.5 px-3 text-right tabular-nums whitespace-nowrap">—</td>
                    <td className="py-2.5 px-3 text-right tabular-nums whitespace-nowrap">—</td>
                    <td className="py-2.5 px-3 text-right tabular-nums whitespace-nowrap">—</td>
                    <td className="py-2.5 px-3 text-right tabular-nums whitespace-nowrap">—</td>
                    <td className="py-2.5 px-3 text-right tabular-nums whitespace-nowrap">—</td>
                    <td className="py-2.5 px-3 text-right tabular-nums whitespace-nowrap">
                      {r.cpiInflation != null ? `${r.cpiInflation.toFixed(1)}%` : '—'}
                    </td>
                    <td className="py-2.5 px-3 text-right tabular-nums whitespace-nowrap">—</td>
                    <td className="py-2.5 px-3 text-right whitespace-nowrap">
                      {r.status === 'FUTURE' ? (
                        <span className="inline-flex items-center gap-1 text-[10px] text-zinc-500 bg-zinc-800/30 px-2 py-0.5 rounded font-sans">
                          <Clock className="w-3 h-3" /> {t('reports.upcoming')}
                        </span>
                      ) : (
                        <span className="text-[10px] text-zinc-600 font-sans">—</span>
                      )}
                    </td>
                  </tr>
                );
              }

              return (
                <tr
                  key={r.monthIndex}
                  onClick={() => onSelectMonth && onSelectMonth(r.monthIndex)}
                  className={`cursor-pointer transition-colors ${
                    isSelected
                      ? 'bg-zinc-800/60 hover:bg-zinc-800/80'
                      : 'hover:bg-zinc-800/30'
                  }`}
                >
                  <td className="py-2.5 px-3 font-sans font-medium text-zinc-200 whitespace-nowrap">
                    <div className="flex items-center gap-2">
                      <span className="w-1.5 h-1.5 rounded-full bg-emerald-400 shrink-0" />
                      <span>{r.monthName}</span>
                    </div>
                  </td>
                  <td className="py-2.5 px-3 text-right font-medium text-zinc-100 tabular-nums whitespace-nowrap">
                    {formatCurrency(r.portfolioValue, false, summary.baseCurrency, locale)}
                  </td>
                  <td
                    className={`py-2.5 px-3 text-right tabular-nums whitespace-nowrap ${getValueColorClass(
                      r.profitGross
                    )}`}
                  >
                    {formatCurrency(r.profitGross, true, summary.baseCurrency, locale)}
                  </td>
                  <td
                    className={`py-2.5 px-3 text-right tabular-nums whitespace-nowrap ${getValueColorClass(
                      r.returnGrossPct
                    )}`}
                  >
                    {formatPercent(r.returnGrossPct, true, 2, locale)}
                  </td>
                  <td
                    className={`py-2.5 px-3 text-right font-semibold tabular-nums whitespace-nowrap ${getValueColorClass(
                      r.profitNet
                    )}`}
                  >
                    {formatCurrency(r.profitNet, true, summary.baseCurrency, locale)}
                  </td>
                  <td
                    className={`py-2.5 px-3 text-right font-semibold tabular-nums whitespace-nowrap ${getValueColorClass(
                      r.returnNetPct
                    )}`}
                  >
                    {formatPercent(r.returnNetPct, true, 2, locale)}
                  </td>
                  <td className="py-2.5 px-3 text-right text-zinc-400 tabular-nums whitespace-nowrap">
                    {r.cpiInflation != null ? `${r.cpiInflation.toFixed(1)}%` : '—'}
                  </td>
                  <td
                    className={`py-2.5 px-3 text-right font-semibold tabular-nums whitespace-nowrap ${
                      r.realProfitPct != null ? getValueColorClass(r.realProfitPct) : 'text-zinc-500'
                    }`}
                  >
                    {r.realProfitPct != null ? formatPercent(r.realProfitPct, true, 2, locale) : '—'}
                  </td>
                  <td className="py-2.5 px-3 text-right font-sans whitespace-nowrap">
                    <button
                      onClick={(e) => {
                        e.stopPropagation();
                        onSelectMonth?.(r.monthIndex);
                      }}
                      className="text-[11px] text-zinc-400 hover:text-emerald-400 hover:bg-zinc-800 px-2.5 py-1 rounded transition inline-flex items-center gap-1"
                    >
                      {t('reports.details')}
                    </button>
                  </td>
                </tr>
              );
            })}
          </tbody>

                    <tfoot className="bg-[#0b0c10] border-t-2 border-zinc-700/80 font-mono text-xs">
            <tr className="font-semibold text-zinc-200">
              <td className="py-3 px-3 font-sans text-xs sm:text-sm text-zinc-100 whitespace-nowrap">
                {ytdLabel}
              </td>
              <td className="py-3 px-3 text-right text-zinc-100 text-xs sm:text-sm tabular-nums whitespace-nowrap">
                {formatCurrency(summary.ytdPortfolioValue, false, summary.baseCurrency, locale)}
              </td>
              <td
                className={`py-3 px-3 text-right tabular-nums whitespace-nowrap ${getValueColorClass(
                  summary.ytdProfitGross
                )}`}
              >
                {formatCurrency(summary.ytdProfitGross, true, summary.baseCurrency, locale)}
              </td>
              <td
                className={`py-3 px-3 text-right tabular-nums whitespace-nowrap ${getValueColorClass(
                  summary.ytdReturnGrossPct
                )}`}
              >
                {formatPercent(summary.ytdReturnGrossPct, true, 2, locale)}
              </td>
              <td
                className={`py-3 px-3 text-right text-xs sm:text-sm tabular-nums whitespace-nowrap ${getValueColorClass(
                  summary.ytdProfitNet
                )}`}
              >
                {formatCurrency(summary.ytdProfitNet, true, summary.baseCurrency, locale)}
              </td>
              <td
                className={`py-3 px-3 text-right text-xs sm:text-sm tabular-nums whitespace-nowrap ${getValueColorClass(
                  summary.ytdReturnNetPct
                )}`}
              >
                {formatPercent(summary.ytdReturnNetPct, true, 2, locale)}
              </td>
              <td className="py-3 px-3 text-right text-zinc-400 tabular-nums whitespace-nowrap">
                {summary.avgCpi != null ? `${summary.avgCpi.toFixed(1)}%` : '—'}
              </td>
              <td
                className={`py-3 px-3 text-right text-xs sm:text-sm tabular-nums whitespace-nowrap ${
                  summary.ytdRealReturnPct != null ? getValueColorClass(summary.ytdRealReturnPct) : 'text-zinc-500'
                }`}
              >
                {summary.ytdRealReturnPct != null ? formatPercent(summary.ytdRealReturnPct, true, 2, locale) : '—'}
              </td>
              <td className="py-3 px-3 text-right font-sans text-emerald-400 text-[11px] whitespace-nowrap">
                {summary.ytdProfitNet >= 0 ? (
                  <span className="inline-flex items-center gap-0.5 justify-end">
                    <ArrowUpRight className="w-3.5 h-3.5" /> {t('reports.inProfit')}
                  </span>
                ) : (
                  <span className="inline-flex items-center gap-0.5 justify-end text-rose-400">
                    <ArrowDownRight className="w-3.5 h-3.5" /> {t('reports.inLoss')}
                  </span>
                )}
              </td>
            </tr>
          </tfoot>
        </table>
      </div>
    </div>
  );
};
