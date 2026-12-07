import React, { useState, useMemo } from 'react';
import { skipToken } from '@reduxjs/toolkit/query';
import { useTranslation } from 'react-i18next';
import { ArrowLeft, Briefcase, CalendarDays, PieChart, TableProperties } from 'lucide-react';
import type { ReportViewMode } from '../types/reports.types.ts';
import { formatAnnualReportSummary } from '../utils/valuationFormatters.ts';
import { formatPercent, sanitizeNearZero, toLocale } from '../utils/format.ts';
import { useActivePortfolio } from '../hooks/useActivePortfolio.ts';
import { useDismissibleError } from '../hooks/useDismissibleError.ts';
import { getApiErrorMessage } from '../api/baseApi.ts';
import { useGetAnnualReportQuery } from '../api/portfolioApi.ts';
import { ErrorBanner } from '../components/common/ErrorBanner.tsx';
import { Button } from '../components/common/Button.tsx';
import { Card } from '../components/common/Card.tsx';
import { Select } from '../components/common/FormFields.tsx';
import { PageHeader } from '../components/common/PageHeader.tsx';
import { PortfolioSelector } from '../components/common/PortfolioSelector.tsx';
import { SegmentedControl } from '../components/common/SegmentedControl.tsx';
import { StatusCard } from '../components/common/StatusCard.tsx';
import { MonthRibbon } from '../components/reports/MonthRibbon.tsx';
import { AnnualSummaryTable } from '../components/reports/AnnualSummaryTable.tsx';
import { MonthDetailView } from '../components/reports/MonthDetailView.tsx';
import { MonthlyProfitBarChart } from '../components/reports/MonthlyProfitBarChart.tsx';

const VIEW_MODES = [
  { mode: 'ANNUAL' as const, icon: TableProperties, labelKey: 'reports.annualSummaryTab' },
  { mode: 'MONTH_DETAIL' as const, icon: PieChart, labelKey: 'reports.monthCardTab' },
];

export const MonthlyReportsPage: React.FC = () => {
  const { t, i18n } = useTranslation();
  const locale = toLocale(i18n.language);
  const [currentYear] = useState(() => new Date().getFullYear());
  const [selection, setSelection] = useState<{ portfolioId: string; year: number } | null>(null);
  const [viewMode, setViewMode] = useState<ReportViewMode>('ANNUAL');
  const [userSelectedMonthIndex, setUserSelectedMonthIndex] = useState<number | null>(null);

  const {
    portfolios,
    activePortfolio,
    activePortfolioId,
    baseCurrency,
    selectPortfolio,
    refetchPortfolios,
    portfoliosFetching,
    portfolioError,
  } = useActivePortfolio();

  const wantedYear = selection?.portfolioId === activePortfolioId ? selection.year : currentYear;
  const reportQuery = useGetAnnualReportQuery(
    activePortfolioId ? { portfolioId: activePortfolioId, year: wantedYear, taxMode: 'NETTO' } : skipToken
  );
  const report = reportQuery.currentData ?? null;
  const loading = portfoliosFetching || reportQuery.isFetching;
  const rawError = portfolioError ?? (reportQuery.isError ? reportQuery.error : undefined);
  const [error, dismissError] = useDismissibleError(
    rawError ? getApiErrorMessage(rawError, 'errors.generalError') : null,
    rawError
  );
  const refreshData = () => {
    if (!activePortfolioId) {
      void refetchPortfolios();
      return;
    }
    if (!reportQuery.isUninitialized) void reportQuery.refetch();
  };

  const availableYears = report?.availableYears?.length ? report.availableYears : [wantedYear];
  const activeYear = availableYears.includes(wantedYear) ? wantedYear : Math.max(...availableYears);

  const summary = useMemo(
    () => formatAnnualReportSummary(report, t, i18n.language),
    [report, t, i18n.language]
  );

  const defaultMonthIndex = summary.records.filter((r) => r.status === 'RECORDED').at(-1)?.monthIndex ?? 0;
  const selectedMonthIndex = userSelectedMonthIndex ?? defaultMonthIndex;

  const selectedRecord =
    summary.records.find((r) => r.monthIndex === selectedMonthIndex) || summary.records[0];

  const handleSelectMonth = (monthIndex: number) => {
    setUserSelectedMonthIndex(monthIndex);
    setViewMode('MONTH_DETAIL');
  };

  return (
    <div className="w-full max-w-[1480px] mx-auto px-4 sm:px-6 lg:px-8 py-6 space-y-6">
      <PageHeader
        title={t('reports.title')}
        subtitle={t('reports.subtitle')}
        actions={
          <>
            {portfolios.length > 1 && (
              <PortfolioSelector
                portfolios={portfolios}
                activePortfolioId={activePortfolioId}
                onSelectPortfolio={(id) => {
                  selectPortfolio(id);
                  setUserSelectedMonthIndex(null);
                }}
                ariaLabel={t('reports.selectPortfolioAria')}
                leadingIcon={
                  <Briefcase
                    className="w-3.5 h-3.5 text-slate-400 absolute left-2.5 top-1/2 -translate-y-1/2 pointer-events-none"
                    strokeWidth={1.6}
                    aria-hidden="true"
                  />
                }
              />
            )}

            <Select
              variant="compact"
              value={activeYear}
              onChange={(e) => {
                if (activePortfolioId) {
                  setSelection({ portfolioId: activePortfolioId, year: Number(e.target.value) });
                }
                setUserSelectedMonthIndex(null);
              }}
              aria-label={t('reports.selectYearAria')}
              className="bg-card border-slate-700/60 text-slate-100 text-xs font-medium w-auto"
            >
              {availableYears.map((y) => (
                <option key={y} value={y} className="bg-panel">
                  {t('reports.yearLabel', { year: y })}
                </option>
              ))}
            </Select>

            <SegmentedControl
              value={viewMode}
              onChange={setViewMode}
              tone="emerald"
              size="md"
              className="h-9 items-center"
              options={VIEW_MODES.map(({ mode, icon: Icon, labelKey }) => ({
                value: mode,
                label: (
                  <span className="inline-flex items-center gap-1.5">
                    <Icon className="w-3.5 h-3.5" strokeWidth={1.6} aria-hidden="true" />
                    <span>{t(labelKey)}</span>
                  </span>
                ),
              }))}
            />
          </>
        }
      />

      <ErrorBanner error={error} onDismiss={dismissError} />

      {loading && !report ? (
        <StatusCard loading title={t('reports.loading')} />
      ) : !report || summary.records.length === 0 ? (
        <StatusCard
          icon={<CalendarDays className="w-8 h-8 text-slate-500" strokeWidth={1.5} />}
          title={t('reports.noReportData')}
          action={
            <Button variant="secondary" onClick={refreshData}>
              {t('reports.retry')}
            </Button>
          }
        />
      ) : (
        <>
          <MonthRibbon
            items={summary.records.map((r) => ({
              id: r.monthIndex,
              shortName: r.shortName,
              hasData: r.status === 'RECORDED',
              positive: sanitizeNearZero(r.returnNetPct, 0.05) >= 0,
              label: formatPercent(r.returnNetPct, true, 1, locale),
            }))}
            selectedId={viewMode === 'MONTH_DETAIL' ? selectedMonthIndex : null}
            onSelect={(id) => handleSelectMonth(Number(id))}
          />

          {viewMode === 'ANNUAL' ? (
            <div className="space-y-6">
              <MonthlyProfitBarChart
                records={summary.records}
                baseCurrency={baseCurrency}
                onSelectMonth={handleSelectMonth}
                selectedMonthIndex={selectedMonthIndex}
              />

              <AnnualSummaryTable
                summary={summary}
                onSelectMonth={handleSelectMonth}
                selectedMonthIndex={selectedMonthIndex}
              />
            </div>
          ) : selectedRecord ? (
            <div className="space-y-6">
              <Card className="px-4 py-3 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                <div className="flex items-center gap-3">
                  <div className="w-9 h-9 rounded-lg bg-elevated border border-slate-700/60 text-emerald-400 flex items-center justify-center font-semibold text-xs font-mono">
                    {selectedRecord.shortName}
                  </div>
                  <div>
                    <h2 className="text-base font-semibold text-white">
                      {selectedRecord.monthName} {selectedRecord.year}
                    </h2>
                    <span className="text-xs text-slate-400">
                      {t('reports.sheetSubtitle')} · {activePortfolio?.name || t('common.defaultPortfolioName')}
                    </span>
                  </div>
                </div>

                <Button
                  variant="secondary"
                  onClick={() => setViewMode('ANNUAL')}
                  className="self-start sm:self-center"
                >
                  <ArrowLeft className="w-3.5 h-3.5" strokeWidth={1.6} aria-hidden="true" />
                  <span>{t('reports.backToAnnual')}</span>
                </Button>
              </Card>

              <MonthDetailView record={selectedRecord} />
            </div>
          ) : null}
        </>
      )}
    </div>
  );
};
