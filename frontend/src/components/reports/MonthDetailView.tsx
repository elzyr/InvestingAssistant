import React from 'react';
import { useTranslation } from 'react-i18next';
import type { MonthlyReportRecord } from '../../types/reports.types.ts';
import {
  formatCurrency,
  formatPercent,
  getValueColorClass,
  toLocale,
} from '../../utils/format.ts';
import { MonthDonutChart } from './MonthDonutChart.tsx';
import { ReportCell } from './ReportCell.tsx';
import { Tfoot, Th, Thead } from '../common/Table.tsx';
import {
  Wallet,
  TrendingUp,
  Percent,
  ShieldCheck,
  Calendar,
} from 'lucide-react';

interface MonthDetailViewProps {
  record: MonthlyReportRecord;
}

interface MonthSummaryCardProps {
  label: string;
  icon: React.ReactNode;
  value: string;
  valueClassName?: string;
  subLabel: string;
  subValue: string;
  subValueClassName?: string;
}

const MonthSummaryCard: React.FC<MonthSummaryCardProps> = ({
  label,
  icon,
  value,
  valueClassName = 'text-zinc-100',
  subLabel,
  subValue,
  subValueClassName = 'text-zinc-300',
}) => (
  <div className="bg-zinc-900/60 border border-zinc-800/80 rounded-xl p-4 flex flex-col justify-between">
    <div className="flex items-center justify-between text-zinc-400">
      <span className="text-xs font-medium">{label}</span>
      {icon}
    </div>
    <div className="mt-2">
      <div className={`text-xl font-bold font-mono tabular-nums ${valueClassName}`}>
        {value}
      </div>
      <div className="text-[11px] text-zinc-400 mt-1 flex items-center gap-1.5 font-mono">
        <span>{subLabel}</span>{' '}
        <span className={`font-medium ${subValueClassName}`}>{subValue}</span>
      </div>
    </div>
  </div>
);

const PanelHeader: React.FC<{ eyebrow: string; title: string; badge: string }> = ({
  eyebrow,
  title,
  badge,
}) => (
  <div className="p-4 sm:p-5 border-b border-zinc-800/80 flex items-center justify-between">
    <div>
      <span className="text-xs font-semibold text-zinc-400 uppercase tracking-wider">{eyebrow}</span>
      <h3 className="text-sm font-medium text-zinc-200 mt-0.5">{title}</h3>
    </div>
    <span className="text-xs font-mono text-zinc-400 bg-zinc-800/40 px-2.5 py-1 rounded border border-zinc-700/40">
      {badge}
    </span>
  </div>
);

export const MonthDetailView: React.FC<MonthDetailViewProps> = ({
  record,
}) => {
  const { t, i18n } = useTranslation();
  const locale = toLocale(i18n.language);
  if (record.status === 'FUTURE') {
    return (
      <div className="bg-zinc-900/50 border border-zinc-800/80 rounded-xl p-12 text-center">
        <Calendar className="w-12 h-12 text-zinc-600 mx-auto mb-3" />
        <h3 className="text-base font-medium text-zinc-300">
          {t('reports.monthWaiting', { month: record.monthName, year: record.year })}
        </h3>
        <p className="text-xs text-zinc-500 mt-1 max-w-md mx-auto">
          {t('reports.monthWaitingDesc')}
        </p>
      </div>
    );
  }

  const currency = record.baseCurrency || 'PLN';
  const fmtMoney = (val: number, signed = false) => formatCurrency(val, signed, currency, locale);
  const fmtPct = (val: number, signed = true) => formatPercent(val, signed, 2, locale);

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <MonthSummaryCard
          label={t('reports.valuation')}
          icon={<Wallet className="w-4 h-4 text-emerald-400" />}
          value={fmtMoney(record.portfolioValue)}
          subLabel={t('reports.invested')}
          subValue={fmtMoney(record.investedTotal)}
        />
        <MonthSummaryCard
          label={t('reports.netProfitBelka')}
          icon={<ShieldCheck className="w-4 h-4 text-emerald-400" />}
          value={fmtMoney(record.profitNet, true)}
          valueClassName={getValueColorClass(record.profitNet)}
          subLabel={t('reports.gross')}
          subValue={fmtMoney(record.profitGross, true)}
        />
        <MonthSummaryCard
          label={t('reports.netReturnRate')}
          icon={<Percent className="w-4 h-4 text-cyan-400" />}
          value={fmtPct(record.returnNetPct)}
          valueClassName={getValueColorClass(record.returnNetPct)}
          subLabel={t('reports.gross')}
          subValue={fmtPct(record.returnGrossPct)}
        />
        <MonthSummaryCard
          label={t('reports.momProfit')}
          icon={<TrendingUp className="w-4 h-4 text-amber-400" />}
          value={fmtMoney(record.profitNetMom, true)}
          valueClassName={getValueColorClass(record.profitNetMom)}
          subLabel={t('reports.momChange')}
          subValue={fmtPct(record.returnNetMomPct)}
          subValueClassName={getValueColorClass(record.returnNetMomPct)}
        />
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
        <div className="lg:col-span-8 bg-zinc-900/50 border border-zinc-800/80 rounded-xl overflow-hidden">
          <PanelHeader
            eyebrow={t('reports.breakdownTitle')}
            title={t('reports.breakdownSubtitle', { month: record.monthName, year: record.year })}
            badge={t('reports.positionsCount', { count: record.breakdown.length })}
          />

          <div className="overflow-x-auto">
            <table className="w-full table-auto text-xs text-left">
              <Thead>
                <tr>
                  <Th align="left" className="px-2.5">{t('reports.category')}</Th>
                  <Th align="right" className="px-2.5">{t('reports.investedLabel')}</Th>
                  <Th align="right" className="px-2.5">{t('reports.valuation')}</Th>
                  <Th align="right" className="px-2.5">{t('reports.grossProfit')}</Th>
                  <Th align="right" className="px-2.5">{t('reports.netProfit')}</Th>
                  <Th align="right" className="px-2.5">{t('reports.grossReturn')}</Th>
                  <Th align="right" className="px-2.5">{t('reports.netReturn')}</Th>
                </tr>
              </Thead>
              <tbody className="divide-y divide-zinc-800/50 font-mono text-[11px] sm:text-xs">
                {record.breakdown.map((item) => (
                  <tr key={item.category} className="hover:bg-zinc-800/30 transition-colors">
                    <td className="py-2.5 px-3 font-sans font-medium text-zinc-200 whitespace-nowrap">
                      <div className="flex items-center gap-2">
                        <span
                          className="w-2.5 h-2.5 rounded-full shrink-0"
                          style={{ backgroundColor: item.color }}
                        />
                        <span className="truncate">{item.category}</span>
                      </div>
                    </td>
                    <ReportCell className="text-zinc-400">{fmtMoney(item.invested)}</ReportCell>
                    <ReportCell className="font-medium text-zinc-100">{fmtMoney(item.currentValue)}</ReportCell>
                    <ReportCell tone={item.profitGross}>{fmtMoney(item.profitGross, true)}</ReportCell>
                    <ReportCell tone={item.profitNet} className="font-semibold">{fmtMoney(item.profitNet, true)}</ReportCell>
                    <ReportCell tone={item.returnGrossPct}>{fmtPct(item.returnGrossPct)}</ReportCell>
                    <ReportCell tone={item.returnNetPct} className="font-semibold">{fmtPct(item.returnNetPct)}</ReportCell>
                  </tr>
                ))}
              </tbody>

              <Tfoot>
                <tr className="font-semibold text-zinc-200">
                  <td className="py-3 px-3 font-sans text-xs sm:text-sm text-zinc-100 whitespace-nowrap">
                    {t('reports.total')}
                  </td>
                  <ReportCell foot className="text-zinc-300">{fmtMoney(record.investedTotal)}</ReportCell>
                  <ReportCell foot className="text-zinc-100 text-xs sm:text-sm">{fmtMoney(record.portfolioValue)}</ReportCell>
                  <ReportCell tone={record.profitGross} foot>{fmtMoney(record.profitGross, true)}</ReportCell>
                  <ReportCell tone={record.profitNet} foot className="text-xs sm:text-sm">{fmtMoney(record.profitNet, true)}</ReportCell>
                  <ReportCell tone={record.returnGrossPct} foot>{fmtPct(record.returnGrossPct)}</ReportCell>
                  <ReportCell tone={record.returnNetPct} foot className="text-xs sm:text-sm">{fmtPct(record.returnNetPct)}</ReportCell>
                </tr>
              </Tfoot>
            </table>
          </div>
        </div>

        <div className="lg:col-span-4">
          <MonthDonutChart
            breakdown={record.breakdown}
            totalValue={record.portfolioValue}
            currency={currency}
          />
        </div>
      </div>

      {record.positions.length > 0 && (
        <div className="bg-zinc-900/50 border border-zinc-800/80 rounded-xl overflow-hidden">
          <PanelHeader
            eyebrow={t('reports.positionsBreakdownTitle')}
            title={t('reports.positionsBreakdownSubtitle', { month: record.monthName, year: record.year })}
            badge={t('reports.positionsCount', { count: record.positions.length })}
          />

          <div className="overflow-x-auto">
            <table className="w-full table-auto text-xs text-left">
              <Thead>
                <tr>
                  <Th align="left" className="px-2.5">{t('reports.position')}</Th>
                  <Th align="right" className="px-2.5">{t('reports.sharePct')}</Th>
                  <Th align="right" className="px-2.5">{t('reports.investedLabel')}</Th>
                  <Th align="right" className="px-2.5">{t('reports.valuation')}</Th>
                  <Th align="right" className="px-2.5">{t('reports.momGain')}</Th>
                  <Th align="right" className="px-2.5">{t('reports.netProfit')}</Th>
                  <Th align="right" className="px-2.5">{t('reports.netReturn')}</Th>
                </tr>
              </Thead>
              <tbody className="divide-y divide-zinc-800/50 font-mono text-[11px] sm:text-xs">
                {record.positions.map((pos) => (
                  <tr key={pos.key} className="hover:bg-zinc-800/30 transition-colors">
                    <td className="py-2.5 px-3 font-sans whitespace-nowrap">
                      <div className="flex items-center gap-2">
                        <span
                          className="w-2.5 h-2.5 rounded-full shrink-0"
                          style={{ backgroundColor: pos.color }}
                        />
                        <div className="min-w-0">
                          <div className="font-semibold text-zinc-100 truncate">{pos.symbol}</div>
                          {pos.name && pos.name !== pos.symbol && (
                            <div className="text-[11px] text-zinc-400 truncate max-w-[220px]">{pos.name}</div>
                          )}
                        </div>
                      </div>
                    </td>
                    <ReportCell className="text-zinc-400">{fmtPct(pos.sharePct, false)}</ReportCell>
                    <ReportCell className="text-zinc-400">{fmtMoney(pos.invested)}</ReportCell>
                    <ReportCell className="font-medium text-zinc-100">{fmtMoney(pos.currentValue)}</ReportCell>
                    <ReportCell tone={pos.profitNetMom} className="font-semibold">{fmtMoney(pos.profitNetMom, true)}</ReportCell>
                    <ReportCell tone={pos.profitNet} className="font-semibold">{fmtMoney(pos.profitNet, true)}</ReportCell>
                    <ReportCell tone={pos.returnNetPct} className="font-semibold">{fmtPct(pos.returnNetPct)}</ReportCell>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </div>
  );
};
