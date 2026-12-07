import React from 'react';
import { useTranslation } from 'react-i18next';
import { ArrowDownRight, ArrowRight, ArrowUpRight, Clock } from 'lucide-react';
import type { AnnualSummaryData } from '../../types/reports.types.ts';
import {
  formatCurrency,
  formatPercent,
  getValueColorClass,
  toLocale,
} from '../../utils/format.ts';
import { Card, CardHeader } from '../common/Card.tsx';
import { Tfoot, Th, Thead } from '../common/Table.tsx';
import { ReportCell } from './ReportCell.tsx';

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
  const fmtCpi = (val: number | null) => (val != null ? formatPercent(val, false, 1, locale) : '—');
  const ytdInProfit = summary.ytdProfitNet >= 0;
  const TrendIcon = ytdInProfit ? ArrowUpRight : ArrowDownRight;

  return (
    <Card overflowHidden>
      <CardHeader
        title={t('reports.annualSummaryTitle', { year: summary.year })}
        subtitle={t('reports.annualSummarySubtitle')}
        right={
          <div className="flex flex-wrap items-center gap-4 text-xs font-mono text-slate-300">
            {summary.ytdTwr != null && (
              <span>
                TWR YTD{' '}
                <strong className={`font-semibold ${getValueColorClass(summary.ytdTwr)}`}>
                  {fmtPct(summary.ytdTwr)}
                </strong>
              </span>
            )}
            <span>
              {t('reports.avgCpi')}{' '}
              <strong className="text-white font-semibold">{fmtCpi(summary.avgCpi)}</strong>
            </span>
          </div>
        }
      />

      <div className="overflow-x-auto">
        <table className="w-full text-xs text-left">
          <Thead>
            <tr>
              <Th className="px-2.5" nowrap>{t('reports.month')}</Th>
              <Th align="right" className="px-2" nowrap>{t('reports.portfolioValue')}</Th>
              <Th align="right" className="px-2" nowrap>{t('reports.grossProfit')}</Th>
              <Th align="right" className="px-2" nowrap>{t('reports.grossReturn')}</Th>
              <Th align="right" className="px-2" nowrap>{t('reports.netProfit')}</Th>
              <Th align="right" className="px-2" nowrap>{t('reports.netReturn')}</Th>
              <Th align="right" className="px-2" nowrap>{t('reports.cpi')}</Th>
              <Th align="right" className="px-2" nowrap>{t('reports.realProfit')}</Th>
              <Th align="right" className="px-2.5" nowrap>{t('reports.action')}</Th>
            </tr>
          </Thead>
          <tbody className="divide-y divide-slate-800/70 font-mono">
            {summary.records.map((r) => {
              const isNonRecorded = r.status === 'FUTURE' || r.status === 'BEFORE_PORTFOLIO';
              const isSelected = selectedMonthIndex === r.monthIndex;

              if (isNonRecorded) {
                return (
                  <tr
                    key={r.monthIndex}
                    className="opacity-60 hover:opacity-80 transition-opacity duration-150 text-slate-400"
                  >
                    <td className="py-2.5 px-2.5 font-sans font-medium text-slate-300 whitespace-nowrap">
                      {r.monthName}
                    </td>
                    {Array.from({ length: 5 }, (_, i) => (
                      <ReportCell key={i} className="px-2">—</ReportCell>
                    ))}
                    <ReportCell className="px-2">{fmtCpi(r.cpiInflation)}</ReportCell>
                    <ReportCell className="px-2">—</ReportCell>
                    <td className="py-2.5 px-2.5 text-right whitespace-nowrap">
                      {r.status === 'FUTURE' ? (
                        <span className="inline-flex items-center gap-1 text-xs text-slate-400 font-sans">
                          <Clock className="w-3.5 h-3.5" strokeWidth={1.6} />
                          <span>{t('reports.upcoming')}</span>
                        </span>
                      ) : (
                        <span className="text-xs text-slate-500 font-sans">—</span>
                      )}
                    </td>
                  </tr>
                );
              }

              return (
                <tr
                  key={r.monthIndex}
                  className={`transition-colors duration-150 ${
                    isSelected
                      ? 'bg-elevated/60 hover:bg-elevated/80'
                      : 'hover:bg-elevated/35'
                  }`}
                >
                  <td className="py-2.5 px-2.5 font-sans font-medium text-slate-100 whitespace-nowrap">
                    <button
                      type="button"
                      onClick={() => onSelectMonth?.(r.monthIndex)}
                      className="text-left hover:text-emerald-400 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 rounded px-1 -mx-1 cursor-pointer transition-colors duration-150"
                    >
                      {r.monthName}
                    </button>
                  </td>
                  <ReportCell className="px-2 font-medium text-white">{fmtMoney(r.portfolioValue)}</ReportCell>
                  <ReportCell tone={r.profitGross} className="px-2">{fmtMoney(r.profitGross, true)}</ReportCell>
                  <ReportCell tone={r.returnGrossPct} className="px-2">{fmtPct(r.returnGrossPct)}</ReportCell>
                  <ReportCell tone={r.profitNet} className="px-2 font-semibold">{fmtMoney(r.profitNet, true)}</ReportCell>
                  <ReportCell tone={r.returnNetPct} className="px-2 font-semibold">{fmtPct(r.returnNetPct)}</ReportCell>
                  <ReportCell className="px-2 text-slate-400">{fmtCpi(r.cpiInflation)}</ReportCell>
                  <ReportCell tone={r.realProfitPct ?? null} className="px-2 font-semibold">
                    {r.realProfitPct != null ? fmtPct(r.realProfitPct) : '—'}
                  </ReportCell>
                  <td className="py-2.5 px-2.5 text-right font-sans whitespace-nowrap">
                    <button
                      type="button"
                      onClick={() => onSelectMonth?.(r.monthIndex)}
                      className="text-xs text-slate-300 hover:text-emerald-400 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 px-1.5 py-1 rounded transition-colors duration-150 inline-flex items-center gap-1 cursor-pointer"
                    >
                      <span>{t('reports.details')}</span>
                      <ArrowRight className="w-3 h-3" strokeWidth={1.6} aria-hidden="true" />
                    </button>
                  </td>
                </tr>
              );
            })}
          </tbody>

          <Tfoot>
            <tr className="font-semibold text-slate-200">
              <td className="py-3 px-2.5 font-sans text-xs text-white whitespace-nowrap">
                {ytdLabel}
              </td>
              <ReportCell foot className="px-2 text-white">{fmtMoney(summary.ytdPortfolioValue)}</ReportCell>
              <ReportCell tone={summary.ytdProfitGross} foot className="px-2">{fmtMoney(summary.ytdProfitGross, true)}</ReportCell>
              <ReportCell tone={summary.ytdReturnGrossPct} foot className="px-2">{fmtPct(summary.ytdReturnGrossPct)}</ReportCell>
              <ReportCell tone={summary.ytdProfitNet} foot className="px-2">{fmtMoney(summary.ytdProfitNet, true)}</ReportCell>
              <ReportCell tone={summary.ytdReturnNetPct} foot className="px-2">{fmtPct(summary.ytdReturnNetPct)}</ReportCell>
              <ReportCell foot className="px-2 text-slate-400">{fmtCpi(summary.avgCpi)}</ReportCell>
              <ReportCell tone={summary.ytdRealReturnPct ?? null} foot className="px-2">
                {summary.ytdRealReturnPct != null ? fmtPct(summary.ytdRealReturnPct) : '—'}
              </ReportCell>
              <td className="py-3 px-2.5 text-right font-sans text-xs whitespace-nowrap">
                <span className={`inline-flex items-center gap-1 justify-end ${ytdInProfit ? 'text-emerald-400' : 'text-rose-400'}`}>
                  <TrendIcon className="w-3.5 h-3.5" strokeWidth={1.6} />
                  <span>{t(ytdInProfit ? 'reports.inProfit' : 'reports.inLoss')}</span>
                </span>
              </td>
            </tr>
          </Tfoot>
        </table>
      </div>
    </Card>
  );
};
