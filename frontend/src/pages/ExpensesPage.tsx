import React from 'react';
import { useTranslation } from 'react-i18next';
import { CalendarDays, Loader2, Receipt, Sparkles, Upload, X } from 'lucide-react';
import { useExpensesPage } from '../hooks/useExpensesPage.ts';
import { formatExpenseCurrency } from '../utils/expenseFormatters.ts';
import { ErrorBanner } from '../components/common/ErrorBanner.tsx';
import { MonthRibbon } from '../components/common/MonthRibbon.tsx';
import { ExpensesHeader } from '../components/expenses/ExpensesHeader.tsx';
import { ExpenseCustomFilterBar } from '../components/expenses/ExpenseCustomFilterBar.tsx';
import { ExpenseKpiGrid } from '../components/expenses/ExpenseKpiGrid.tsx';
import { ExpenseCategoryBreakdown } from '../components/expenses/ExpenseCategoryBreakdown.tsx';
import { ExpenseMonthlyTrendChart } from '../components/expenses/ExpenseMonthlyTrendChart.tsx';
import { ExpenseSmartInsights } from '../components/expenses/ExpenseSmartInsights.tsx';
import { ExpenseTransactionsTable } from '../components/expenses/ExpenseTransactionsTable.tsx';
import { ExpenseStatementsAndRulesPanel } from '../components/expenses/ExpenseStatementsAndRulesPanel.tsx';
import { ExpenseAnnualSummary } from '../components/expenses/ExpenseAnnualSummary.tsx';
import { StatementUploadModal } from '../components/expenses/StatementUploadModal.tsx';

export const ExpensesPage: React.FC = () => {
  const { t } = useTranslation();
  const page = useExpensesPage();
  const { analytics, activeMonthCell, activeYear, viewMode, currency, locale } = page;

  const ribbonItems = page.yearGrid.months.map((m) => ({
    id: m.monthIndex,
    shortName: m.shortName,
    hasData: Boolean(m.hasData && m.point),
    positive: (m.point?.netCashflow ?? 0) >= 0,
    label: m.point ? formatExpenseCurrency(m.point.expenses, false, currency, locale) : '',
  }));

  return (
    <div className="w-full max-w-[1920px] mx-auto px-6 lg:px-8 py-6 space-y-6">
      <ExpensesHeader
        hasAnyData={page.hasAnyData}
        activeYear={activeYear}
        availableYears={page.availableYears}
        onSwitchYear={page.switchYear}
        viewMode={viewMode}
        onSwitchViewMode={page.switchViewMode}
        reclassifying={page.reclassifying}
        onReclassify={page.runReclassify}
        canExport={Boolean(analytics?.transactions.length)}
        onExport={page.exportCsv}
        isRefreshing={page.isRefreshing}
        onReload={page.reload}
        onImport={() => page.setUploadOpen(true)}
      />

      <ErrorBanner error={page.error} onDismiss={page.dismissError} />

      {page.reclassifyNotice && (
        <div className="flex items-center justify-between gap-3 px-4 py-2.5 rounded-xl bg-emerald-950/35 border border-emerald-700/40 text-xs text-emerald-200">
          <div className="flex flex-wrap items-center gap-2">
            <Sparkles className="w-4 h-4 text-emerald-400 shrink-0" />
            <span>
              {t('expenses.reclassifySuccess', {
                processed: page.reclassifyNotice.processedCount,
                updated: page.reclassifyNotice.updatedCount,
              })}
            </span>
            {page.reclassifyNotice.aiWarning && (
              <span className="text-amber-300">({page.reclassifyNotice.aiWarning})</span>
            )}
          </div>
          <button
            type="button"
            onClick={page.dismissReclassifyNotice}
            aria-label={t('common.close')}
            className="text-zinc-400 hover:text-zinc-200 cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>
      )}

      {page.isRefreshing && !analytics ? (
        <div className="bg-zinc-900/40 border border-zinc-800/80 rounded-xl p-12 text-center flex flex-col items-center justify-center">
          <Loader2 className="w-8 h-8 text-emerald-400 animate-spin mb-3" />
          <span className="text-sm text-zinc-300">{t('expenses.loading')}</span>
        </div>
      ) : !page.hasAnyData ? (
        <div className="bg-zinc-900/40 border border-zinc-800/80 rounded-xl p-12 text-center flex flex-col items-center justify-center gap-3">
          <Receipt className="w-10 h-10 text-zinc-500" />
          <h2 className="text-base font-semibold text-zinc-200">{t('expenses.emptyTitle')}</h2>
          <p className="text-xs sm:text-sm text-zinc-400 max-w-md">{t('expenses.emptySubtitle')}</p>
          <button
            type="button"
            onClick={() => page.setUploadOpen(true)}
            className="mt-2 inline-flex items-center gap-2 px-4 py-2 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white text-xs sm:text-sm font-semibold transition cursor-pointer"
          >
            <Upload className="w-4 h-4" />
            <span>{t('expenses.emptyCta')}</span>
          </button>
        </div>
      ) : analytics ? (
        <>
          {viewMode !== 'CUSTOM' ? (
            <MonthRibbon
              items={ribbonItems}
              selectedId={viewMode === 'MONTH_DETAIL' ? (activeMonthCell?.monthIndex ?? null) : null}
              onSelect={(id) => page.selectMonth(Number(id))}
            />
          ) : (
            <ExpenseCustomFilterBar
              preset={page.preset}
              onSelectPreset={page.selectPreset}
              fromDate={page.fromDate}
              onFromDateChange={page.changeFromDate}
              toDate={page.toDate}
              onToDateChange={page.changeToDate}
              statements={page.statements}
              statementId={page.statementId}
              onStatementChange={page.setStatementId}
            />
          )}

          {viewMode === 'ANNUAL' ? (
            <ExpenseAnnualSummary
              grid={page.yearGrid}
              currency={currency}
              selectedMonthIndex={activeMonthCell?.monthIndex ?? null}
              onSelectMonth={page.selectMonth}
            />
          ) : (
            <>
              {viewMode === 'MONTH_DETAIL' && activeMonthCell && (
                <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 bg-zinc-900/60 border border-zinc-800/80 px-4 py-3 rounded-xl">
                  <div className="flex items-center gap-3">
                    <div className="w-9 h-9 rounded-lg bg-emerald-500/10 border border-emerald-500/20 text-emerald-400 flex items-center justify-center font-bold text-sm">
                      {activeMonthCell.shortName}
                    </div>
                    <div>
                      <h2 className="text-base font-bold text-zinc-100">
                        {activeMonthCell.monthName} {activeYear}
                      </h2>
                      <span className="text-xs text-zinc-400">
                        {t('expenses.monthCardSubtitle', {
                          count: activeMonthCell.point?.transactionCount ?? analytics.transactions.length,
                        })}
                      </span>
                    </div>
                  </div>

                  <button
                    type="button"
                    onClick={() => page.switchViewMode('ANNUAL')}
                    className="text-xs text-zinc-400 hover:text-zinc-200 bg-zinc-800/60 hover:bg-zinc-800 px-3 py-1.5 rounded-lg border border-zinc-700/60 transition cursor-pointer self-start sm:self-auto"
                  >
                    {t('expenses.backToAnnual')}
                  </button>
                </div>
              )}

              {page.isEmptyMonthCard && activeMonthCell ? (
                <div className="bg-zinc-900/40 border border-zinc-800/80 rounded-xl p-10 text-center flex flex-col items-center justify-center gap-3">
                  <CalendarDays className="w-9 h-9 text-zinc-500" />
                  <h3 className="text-sm font-semibold text-zinc-200">
                    {t('expenses.emptyMonthTitle', { month: activeMonthCell.monthName, year: activeYear })}
                  </h3>
                  <p className="text-xs text-zinc-400 max-w-md">{t('expenses.emptyMonthDesc')}</p>
                </div>
              ) : (
                <>
                  <ExpenseKpiGrid kpis={analytics.kpis} currency={currency} />

                  <div className="grid grid-cols-1 xl:grid-cols-12 gap-6">
                    <div className="xl:col-span-7 space-y-6">
                      <ExpenseCategoryBreakdown
                        breakdown={analytics.categoryBreakdown}
                        topMerchants={analytics.topMerchants}
                        totalExpenses={analytics.kpis.totalExpenses}
                        currency={currency}
                        selectedCategory={page.selectedCategory}
                        onSelectCategory={page.setSelectedCategory}
                      />
                      {viewMode === 'CUSTOM' && (
                        <ExpenseMonthlyTrendChart points={analytics.monthlyTrend} currency={currency} />
                      )}
                    </div>

                    <div className="xl:col-span-5">
                      <ExpenseSmartInsights
                        insights={analytics.insights}
                        recurringCharges={analytics.recurringCharges}
                        outliers={analytics.outliers}
                        currency={currency}
                      />
                    </div>
                  </div>

                  <ExpenseTransactionsTable
                    transactions={analytics.transactions}
                    selectedCategory={page.selectedCategory}
                    onSelectCategory={page.setSelectedCategory}
                    onUpdateTransaction={page.updateExpenseTransaction}
                  />
                </>
              )}
            </>
          )}

          <ExpenseStatementsAndRulesPanel
            statements={page.statements}
            rules={page.rules}
            activeStatementId={viewMode === 'CUSTOM' ? page.statementId : ''}
            onSelectStatement={page.selectStatement}
            onDeleteStatement={page.removeStatement}
            onDeleteRule={page.removeRule}
          />
        </>
      ) : null}

      <StatementUploadModal
        isOpen={page.uploadOpen}
        onClose={() => page.setUploadOpen(false)}
        status={page.status}
        onCommitted={page.showCommittedMonth}
      />
    </div>
  );
};
