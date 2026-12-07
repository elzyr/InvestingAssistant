import React from 'react';
import { useTranslation } from 'react-i18next';
import { Calendar } from 'lucide-react';
import type { MonthlyReportRecord } from '../../types/reports.types.ts';
import {
  formatCurrency,
  formatPercent,
  getValueColorClass,
  toLocale,
} from '../../utils/format.ts';
import { Card, CardHeader } from '../common/Card.tsx';
import { StatCard } from '../common/StatCard.tsx';
import { StatusCard } from '../common/StatusCard.tsx';
import { Tfoot, Th, Thead } from '../common/Table.tsx';
import { MonthDonutChart } from './MonthDonutChart.tsx';
import { ReportCell } from './ReportCell.tsx';

interface MonthDetailViewProps {
  record: MonthlyReportRecord;
}

export const MonthDetailView: React.FC<MonthDetailViewProps> = ({ record }) => {
  const { t, i18n } = useTranslation();
  const locale = toLocale(i18n.language);
  if (record.status === 'FUTURE') {
    return (
      <StatusCard
        icon={<Calendar className="w-10 h-10 text-slate-500" strokeWidth={1.5} />}
        title={t('reports.monthWaiting', { month: record.monthName, year: record.year })}
        description={t('reports.monthWaitingDesc')}
      />
    );
  }

  const currency = record.baseCurrency || 'PLN';
  const fmtMoney = (val: number, signed = false) => formatCurrency(val, signed, currency, locale);
  const fmtPct = (val: number, signed = true) => formatPercent(val, signed, 2, locale);

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3">
        <StatCard
          label={t('reports.valuation')}
          value={fmtMoney(record.portfolioValue)}
          valueClassName="text-white"
          subValue={
            <span>
              {t('reports.invested')} <span className="text-slate-200">{fmtMoney(record.investedTotal)}</span>
            </span>
          }
        />
        <StatCard
          label={t('reports.netProfitBelka')}
          value={fmtMoney(record.profitNet, true)}
          valueClassName={getValueColorClass(record.profitNet)}
          subValue={
            <span>
              {t('reports.gross')} <span className="text-slate-200">{fmtMoney(record.profitGross, true)}</span>
            </span>
          }
        />
        <StatCard
          label={t('reports.netReturnRate')}
          value={fmtPct(record.returnNetPct)}
          valueClassName={getValueColorClass(record.returnNetPct)}
          subValue={
            <span>
              {t('reports.gross')} <span className="text-slate-200">{fmtPct(record.returnGrossPct)}</span>
            </span>
          }
        />
        <StatCard
          label={t('reports.momProfit')}
          value={fmtMoney(record.profitNetMom, true)}
          valueClassName={getValueColorClass(record.profitNetMom)}
          subValue={
            <span>
              {t('reports.momChange')}{' '}
              <span className={getValueColorClass(record.returnNetMomPct)}>
                {fmtPct(record.returnNetMomPct)}
              </span>
            </span>
          }
        />
      </div>

      <div className="grid grid-cols-1 2xl:grid-cols-12 gap-6 items-start">
        <Card overflowHidden className="2xl:col-span-8">
          <CardHeader
            title={t('reports.breakdownTitle')}
            subtitle={t('reports.breakdownSubtitle', { month: record.monthName, year: record.year })}
            right={
              <span className="text-xs font-mono text-slate-400">
                {t('reports.positionsCount', { count: record.breakdown.length })}
              </span>
            }
          />

          <div className="overflow-x-auto">
            <table className="w-full table-auto text-xs text-left">
              <Thead>
                <tr>
                  <Th align="left" className="px-2.5">{t('reports.category')}</Th>
                  <Th align="right" className="px-2">{t('reports.investedLabel')}</Th>
                  <Th align="right" className="px-2">{t('reports.valuation')}</Th>
                  <Th align="right" className="px-2">{t('reports.grossProfit')}</Th>
                  <Th align="right" className="px-2">{t('reports.netProfit')}</Th>
                  <Th align="right" className="px-2">{t('reports.grossReturn')}</Th>
                  <Th align="right" className="px-2.5">{t('reports.netReturn')}</Th>
                </tr>
              </Thead>
              <tbody className="divide-y divide-slate-800/70 font-mono text-xs">
                {record.breakdown.map((item) => (
                  <tr key={item.category} className="hover:bg-elevated/35 transition-colors duration-150">
                    <td className="py-2.5 px-2.5 font-sans font-medium text-slate-100 whitespace-nowrap">
                      <div className="flex items-center gap-2">
                        <span
                          className="w-2.5 h-2.5 rounded-full shrink-0"
                          style={{ backgroundColor: item.color }}
                        />
                        <span className="truncate">{item.category}</span>
                      </div>
                    </td>
                    <ReportCell className="px-2 text-slate-400">{fmtMoney(item.invested)}</ReportCell>
                    <ReportCell className="px-2 font-medium text-white">{fmtMoney(item.currentValue)}</ReportCell>
                    <ReportCell tone={item.profitGross} className="px-2">{fmtMoney(item.profitGross, true)}</ReportCell>
                    <ReportCell tone={item.profitNet} className="px-2 font-semibold">{fmtMoney(item.profitNet, true)}</ReportCell>
                    <ReportCell tone={item.returnGrossPct} className="px-2">{fmtPct(item.returnGrossPct)}</ReportCell>
                    <ReportCell tone={item.returnNetPct} className="px-2.5 font-semibold">{fmtPct(item.returnNetPct)}</ReportCell>
                  </tr>
                ))}
              </tbody>

              <Tfoot>
                <tr className="font-semibold text-slate-200">
                  <td className="py-3 px-2.5 font-sans text-xs text-white whitespace-nowrap">
                    {t('reports.total')}
                  </td>
                  <ReportCell foot className="px-2 text-slate-300">{fmtMoney(record.investedTotal)}</ReportCell>
                  <ReportCell foot className="px-2 text-white">{fmtMoney(record.portfolioValue)}</ReportCell>
                  <ReportCell tone={record.profitGross} foot className="px-2">{fmtMoney(record.profitGross, true)}</ReportCell>
                  <ReportCell tone={record.profitNet} foot className="px-2">{fmtMoney(record.profitNet, true)}</ReportCell>
                  <ReportCell tone={record.returnGrossPct} foot className="px-2">{fmtPct(record.returnGrossPct)}</ReportCell>
                  <ReportCell tone={record.returnNetPct} foot className="px-2.5">{fmtPct(record.returnNetPct)}</ReportCell>
                </tr>
              </Tfoot>
            </table>
          </div>
        </Card>

        <div className="2xl:col-span-4">
          <MonthDonutChart
            breakdown={record.breakdown}
            totalValue={record.portfolioValue}
            currency={currency}
          />
        </div>
      </div>

      {record.positions.length > 0 && (
        <Card overflowHidden>
          <CardHeader
            title={t('reports.positionsBreakdownTitle')}
            subtitle={t('reports.positionsBreakdownSubtitle', { month: record.monthName, year: record.year })}
            right={
              <span className="text-xs font-mono text-slate-400">
                {t('reports.positionsCount', { count: record.positions.length })}
              </span>
            }
          />

          <div className="overflow-x-auto">
            <table className="w-full table-auto text-xs text-left">
              <Thead>
                <tr>
                  <Th align="left" className="px-3">{t('reports.position')}</Th>
                  <Th align="right" className="px-2.5">{t('reports.sharePct')}</Th>
                  <Th align="right" className="px-2.5">{t('reports.investedLabel')}</Th>
                  <Th align="right" className="px-2.5">{t('reports.valuation')}</Th>
                  <Th align="right" className="px-2.5">{t('reports.momGain')}</Th>
                  <Th align="right" className="px-2.5">{t('reports.netProfit')}</Th>
                  <Th align="right" className="px-3">{t('reports.netReturn')}</Th>
                </tr>
              </Thead>
              <tbody className="divide-y divide-slate-800/70 font-mono text-xs">
                {record.positions.map((pos) => (
                  <tr key={pos.key} className="hover:bg-elevated/35 transition-colors duration-150">
                    <td className="py-2.5 px-3 font-sans whitespace-nowrap">
                      <div className="flex items-center gap-2">
                        <span
                          className="w-2.5 h-2.5 rounded-full shrink-0"
                          style={{ backgroundColor: pos.color }}
                        />
                        <div className="min-w-0">
                          <div className="font-semibold text-white truncate">{pos.symbol}</div>
                          {pos.name && pos.name !== pos.symbol && (
                            <div className="text-xs text-slate-400 truncate max-w-[220px]">{pos.name}</div>
                          )}
                        </div>
                      </div>
                    </td>
                    <ReportCell className="text-slate-400">{fmtPct(pos.sharePct, false)}</ReportCell>
                    <ReportCell className="text-slate-400">{fmtMoney(pos.invested)}</ReportCell>
                    <ReportCell className="font-medium text-white">{fmtMoney(pos.currentValue)}</ReportCell>
                    <ReportCell tone={pos.profitNetMom} className="font-semibold">{fmtMoney(pos.profitNetMom, true)}</ReportCell>
                    <ReportCell tone={pos.profitNet} className="font-semibold">{fmtMoney(pos.profitNet, true)}</ReportCell>
                    <ReportCell tone={pos.returnNetPct} className="font-semibold">{fmtPct(pos.returnNetPct)}</ReportCell>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </Card>
      )}
    </div>
  );
};
