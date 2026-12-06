import React from 'react';
import { useTranslation } from 'react-i18next';
import type { AnnualSummaryData } from '../../types/reports.types.ts';
import {
  formatCurrency,
  formatPercent,
  getValueColorClass,
  toLocale,
} from '../../utils/format.ts';
import { ArrowUpRight, ArrowDownRight, Clock } from 'lucide-react';
import { ReportCell } from './ReportCell.tsx';
import { Tfoot, Th, Thead } from '../common/Table.tsx';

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
  const locale = toLocale(i18n.language);
  const recordedRecords = summary.records.filter((r) => r.status === 'RECORDED');
  const latestRecordedMonth =
    recordedRecords.length > 0
      ? recordedRecords[recordedRecords.length - 1].monthName
      : '';
  const ytdLabel = latestRecordedMonth
    ? t('reports.ytdSummaryWithMonth', { month: latestRecordedMonth })
    : t('reports.ytdSummary');

  const fmtMoney = (val: number, signed = false) =>
    formatCurrency(val, signed, summary.baseCurrency, locale);
  const fmtPct = (val: number) => formatPercent(val, true, 2, locale);
  const fmtCpi = (val: number | null) => (val != null ? `${val.toFixed(1)}%` : '—');
  const ytdInProfit = summary.ytdProfitNet >= 0;
  const TrendIcon = ytdInProfit ? ArrowUpRight : ArrowDownRight;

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
                {fmtPct(summary.ytdTwr)}
              </span>
            </div>
          )}
          <div className="text-xs font-mono text-zinc-400 bg-zinc-800/40 px-3 py-1.5 rounded-lg border border-zinc-700/40">
            {t('reports.avgCpi')} <span className="text-zinc-200 font-semibold">{fmtCpi(summary.avgCpi)}</span>
          </div>
        </div>
      </div>

      <div className="overflow-x-auto">
        <table className="w-full text-xs text-left">
          <Thead>
            <tr>
              <Th className="px-2">{t('reports.month')}</Th>
              <Th align="right" className="px-2">{t('reports.portfolioValue')}</Th>
              <Th align="right" className="px-2">{t('reports.grossProfit')}</Th>
              <Th align="right" className="px-2">{t('reports.grossReturn')}</Th>
              <Th align="right" className="px-2">{t('reports.netProfit')}</Th>
              <Th align="right" className="px-2">{t('reports.netReturn')}</Th>
              <Th align="right" className="px-2">{t('reports.cpi')}</Th>
              <Th align="right" className="px-2">{t('reports.realProfit')}</Th>
              <Th align="right" className="px-2">{t('reports.action')}</Th>
            </tr>
          </Thead>
          <tbody className="divide-y divide-zinc-800/50 font-mono">
            {summary.records.map((r) => {
              const isNonRecorded = r.status === 'FUTURE' || r.status === 'BEFORE_PORTFOLIO';
              const isSelected = selectedMonthIndex === r.monthIndex;

              if (isNonRecorded) {
                return (
                  <tr
                    key={r.monthIndex}
                    className="opacity-60 hover:opacity-80 transition text-zinc-400"
                  >
                    <td className="py-2.5 px-2 font-sans font-medium text-zinc-300 whitespace-nowrap">
                      {r.monthName}
                    </td>
                    {Array.from({ length: 5 }, (_, i) => (
                      <ReportCell key={i} className="px-2">—</ReportCell>
                    ))}
                    <ReportCell className="px-2">{fmtCpi(r.cpiInflation)}</ReportCell>
                    <ReportCell className="px-2">—</ReportCell>
                    <td className="py-2.5 px-2 text-right whitespace-nowrap">
                      {r.status === 'FUTURE' ? (
                        <span className="inline-flex items-center gap-1 text-[10px] text-zinc-400 bg-zinc-800/40 px-2 py-0.5 rounded font-sans">
                          <Clock className="w-3 h-3" /> {t('reports.upcoming')}
                        </span>
                      ) : (
                        <span className="text-[10px] text-zinc-400 font-sans">—</span>
                      )}
                    </td>
                  </tr>
                );
              }

              return (
                <tr
                  key={r.monthIndex}
                  className={`transition-colors ${
                    isSelected
                      ? 'bg-zinc-800/60 hover:bg-zinc-800/80'
                      : 'hover:bg-zinc-800/30'
                  }`}
                >
                  <td className="py-2.5 px-2 font-sans font-medium text-zinc-200 whitespace-nowrap">
                    <button
                      type="button"
                      onClick={() => onSelectMonth?.(r.monthIndex)}
                      className="flex items-center gap-2 text-left hover:text-emerald-300 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 rounded px-1 -mx-1 cursor-pointer"
                    >
                      <span className="w-1.5 h-1.5 rounded-full bg-emerald-400 shrink-0" />
                      <span>{r.monthName}</span>
                    </button>
                  </td>
                  <ReportCell className="px-2 font-medium text-zinc-100">{fmtMoney(r.portfolioValue)}</ReportCell>
                  <ReportCell tone={r.profitGross} className="px-2">{fmtMoney(r.profitGross, true)}</ReportCell>
                  <ReportCell tone={r.returnGrossPct} className="px-2">{fmtPct(r.returnGrossPct)}</ReportCell>
                  <ReportCell tone={r.profitNet} className="px-2 font-semibold">{fmtMoney(r.profitNet, true)}</ReportCell>
                  <ReportCell tone={r.returnNetPct} className="px-2 font-semibold">{fmtPct(r.returnNetPct)}</ReportCell>
                  <ReportCell className="px-2 text-zinc-400">{fmtCpi(r.cpiInflation)}</ReportCell>
                  <ReportCell tone={r.realProfitPct ?? null} className="px-2 font-semibold">{r.realProfitPct != null ? fmtPct(r.realProfitPct) : '—'}</ReportCell>
                  <td className="py-2.5 px-2 text-right font-sans whitespace-nowrap">
                    <button
                      type="button"
                      onClick={() => onSelectMonth?.(r.monthIndex)}
                      className="text-[11px] text-zinc-300 hover:text-emerald-400 hover:bg-zinc-800 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 px-2 py-1 rounded transition inline-flex items-center gap-1 cursor-pointer"
                    >
                      {t('reports.details')}
                    </button>
                  </td>
                </tr>
              );
            })}
          </tbody>

                    <Tfoot>
            <tr className="font-semibold text-zinc-200">
              <td className="py-3 px-3 font-sans text-xs sm:text-sm text-zinc-100 whitespace-nowrap">
                {ytdLabel}
              </td>
              <ReportCell foot className="text-zinc-100 text-xs sm:text-sm">{fmtMoney(summary.ytdPortfolioValue)}</ReportCell>
              <ReportCell tone={summary.ytdProfitGross} foot>{fmtMoney(summary.ytdProfitGross, true)}</ReportCell>
              <ReportCell tone={summary.ytdReturnGrossPct} foot>{fmtPct(summary.ytdReturnGrossPct)}</ReportCell>
              <ReportCell tone={summary.ytdProfitNet} foot className="text-xs sm:text-sm">{fmtMoney(summary.ytdProfitNet, true)}</ReportCell>
              <ReportCell tone={summary.ytdReturnNetPct} foot className="text-xs sm:text-sm">{fmtPct(summary.ytdReturnNetPct)}</ReportCell>
              <ReportCell foot className="text-zinc-400">{fmtCpi(summary.avgCpi)}</ReportCell>
              <ReportCell tone={summary.ytdRealReturnPct ?? null} foot className="text-xs sm:text-sm">{summary.ytdRealReturnPct != null ? fmtPct(summary.ytdRealReturnPct) : '—'}</ReportCell>
              <td className="py-3 px-3 text-right font-sans text-[11px] whitespace-nowrap">
                <span className={`inline-flex items-center gap-0.5 justify-end ${ytdInProfit ? 'text-emerald-400' : 'text-rose-400'}`}>
                  <TrendIcon className="w-3.5 h-3.5" /> {t(ytdInProfit ? 'reports.inProfit' : 'reports.inLoss')}
                </span>
              </td>
            </tr>
          </Tfoot>
        </table>
      </div>
    </div>
  );
};
