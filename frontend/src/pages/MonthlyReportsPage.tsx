import React, { useState, useMemo } from 'react';
import { skipToken } from '@reduxjs/toolkit/query';
import { useTranslation } from 'react-i18next';
import type { ReportViewMode } from '../types/reports.types.ts';
import { formatAnnualReportSummary } from '../utils/valuationFormatters.ts';
import { formatPercent, sanitizeNearZero } from '../utils/format.ts';
import { useActivePortfolio } from '../hooks/useActivePortfolio.ts';
import { useDismissibleError } from '../hooks/useDismissibleError.ts';
import { getApiErrorMessage } from '../api/baseApi.ts';
import { useGetAnnualReportQuery } from '../api/portfolioApi.ts';
import { ErrorBanner } from '../components/common/ErrorBanner.tsx';
import { Button } from '../components/common/Button.tsx';
import { MonthRibbon } from '../components/reports/MonthRibbon.tsx';
import { PortfolioSelector } from '../components/common/PortfolioSelector.tsx';
import { AnnualSummaryTable } from '../components/reports/AnnualSummaryTable.tsx';
import { MonthDetailView } from '../components/reports/MonthDetailView.tsx';
import { MonthlyProfitBarChart } from '../components/reports/MonthlyProfitBarChart.tsx';
import {
  CalendarDays,
  TableProperties,
  PieChart,
  ChevronDown,
  Briefcase,
  Loader2,
} from 'lucide-react';

const VIEW_MODES = [
  { mode: 'ANNUAL', icon: TableProperties, labelKey: 'reports.annualSummaryTab' },
  { mode: 'MONTH_DETAIL', icon: PieChart, labelKey: 'reports.monthCardTab' },
] as const;

export const MonthlyReportsPage: React.FC = () => {
  const { t, i18n } = useTranslation();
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

  // Sync the clamped year into the query input (settles after one extra render)
  if (activePortfolioId && activeYear !== wantedYear) {
    setSelection({ portfolioId: activePortfolioId, year: activeYear });
  }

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
    <div className="w-full max-w-[1920px] mx-auto px-6 lg:px-8 py-6 space-y-6">
            <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 pb-4 border-b border-zinc-800/80">
        <div>
          <div className="flex items-center gap-2 text-xs text-zinc-400 mb-1">
            <CalendarDays className="w-4 h-4 text-emerald-400" />
            <span>{t('reports.badge')}</span>
          </div>
          <h1 className="text-xl sm:text-2xl font-bold text-zinc-100 tracking-tight">
            {t('reports.title')}
          </h1>
          <p className="text-xs sm:text-sm text-zinc-400 mt-0.5">
            {t('reports.subtitle')}
          </p>
        </div>

                <div className="flex flex-wrap items-center gap-2.5">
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
                <Briefcase className="w-3.5 h-3.5 text-zinc-400 absolute left-2.5 top-1/2 -translate-y-1/2 pointer-events-none" />
              }
              selectClassName="appearance-none bg-zinc-900 border border-zinc-700/80 text-zinc-200 text-xs sm:text-sm font-semibold rounded-lg pl-8 pr-8 py-2 cursor-pointer hover:border-zinc-500 focus:outline-none focus:ring-1 focus:ring-emerald-500"
            />
          )}

                    <div className="relative">
            <select
              value={activeYear}
              onChange={(e) => {
                if (activePortfolioId) {
                  setSelection({ portfolioId: activePortfolioId, year: Number(e.target.value) });
                }
                setUserSelectedMonthIndex(null);
              }}
              aria-label={t('reports.selectYearAria')}
              className="appearance-none bg-zinc-900 border border-zinc-700/80 text-zinc-200 text-xs sm:text-sm font-semibold rounded-lg pl-3 pr-8 py-2 cursor-pointer hover:border-zinc-500 focus:outline-none focus:ring-1 focus:ring-emerald-500"
            >
              {availableYears.map((y) => (
                <option key={y} value={y}>
                  {t('reports.yearLabel', { year: y })}
                </option>
              ))}
            </select>
            <ChevronDown className="w-4 h-4 text-zinc-400 absolute right-2.5 top-1/2 -translate-y-1/2 pointer-events-none" />
          </div>

                    <div className="inline-flex rounded-lg bg-zinc-900/90 p-1 border border-zinc-800 text-xs font-medium">
            {VIEW_MODES.map(({ mode, icon: Icon, labelKey }) => (
              <button
                key={mode}
                onClick={() => setViewMode(mode)}
                className={`flex items-center gap-1.5 px-3 py-1.5 rounded-md transition ${
                  viewMode === mode
                    ? 'bg-zinc-800 text-emerald-400 shadow-sm font-semibold'
                    : 'text-zinc-400 hover:text-zinc-200'
                }`}
              >
                <Icon className="w-3.5 h-3.5" />
                <span>{t(labelKey)}</span>
              </button>
            ))}
          </div>
        </div>
      </div>

      <ErrorBanner error={error} onDismiss={dismissError} />

      {loading && !report ? (
        <div className="bg-zinc-900/40 border border-zinc-800/80 rounded-xl p-12 text-center flex flex-col items-center justify-center">
          <Loader2 className="w-8 h-8 text-emerald-400 animate-spin mb-3" />
          <span className="text-sm text-zinc-300">{t('reports.loading')}</span>
        </div>
      ) : !report || summary.records.length === 0 ? (
        <div className="bg-zinc-900/40 border border-zinc-800/80 rounded-xl p-12 text-center flex flex-col items-center justify-center gap-3">
          <CalendarDays className="w-8 h-8 text-zinc-500" />
          <p className="text-sm font-medium text-zinc-300">{t('reports.noReportData')}</p>
          <Button
            variant="secondary"
            onClick={refreshData}
            className="rounded-lg bg-zinc-800 hover:bg-zinc-700 border-zinc-700 font-semibold text-zinc-200"
          >
            {t('reports.retry')}
          </Button>
        </div>
      ) : (
        <>
          <MonthRibbon
            items={summary.records.map((r) => ({
              id: r.monthIndex,
              shortName: r.shortName,
              hasData: r.status === 'RECORDED',
              positive: sanitizeNearZero(r.returnNetPct, 0.05) >= 0,
              label: formatPercent(r.returnNetPct, true, 1),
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
                            <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 bg-zinc-900/60 border border-zinc-800/80 px-4 py-3 rounded-xl">
                <div className="flex items-center gap-3">
                  <div className="w-9 h-9 rounded-lg bg-emerald-500/10 border border-emerald-500/20 text-emerald-400 flex items-center justify-center font-bold text-sm">
                    {selectedRecord.shortName}
                  </div>
                  <div>
                    <h2 className="text-base font-bold text-zinc-100">
                      {selectedRecord.monthName} {selectedRecord.year}
                    </h2>
                    <span className="text-xs text-zinc-400">
                      {t('reports.sheetSubtitle')} &bull; {activePortfolio?.name || t('common.defaultPortfolioName')}
                    </span>
                  </div>
                </div>

                <Button
                  variant="secondary"
                  onClick={() => setViewMode('ANNUAL')}
                  className="self-start sm:self-center text-zinc-400 hover:text-zinc-200 bg-zinc-800/60 px-3 rounded-lg border-zinc-700/60 font-normal"
                >
                  {t('reports.backToAnnual')}
                </Button>
              </div>

                            <MonthDetailView record={selectedRecord} />
            </div>
          ) : null}
        </>
      )}
    </div>
  );
};
