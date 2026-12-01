import { useCallback, useMemo, useState } from 'react';
import { skipToken } from '@reduxjs/toolkit/query';
import { useTranslation } from 'react-i18next';
import { baseApi, getApiErrorMessage } from '../api/baseApi.ts';
import {
  useDeleteMerchantRuleMutation,
  useDeleteStatementMutation,
  useGetExpenseAnalyticsQuery,
  useGetExpenseRulesQuery,
  useGetExpenseStatementsQuery,
  useGetExpenseStatusQuery,
  useReclassifyExpensesMutation,
  useUpdateExpenseTransactionMutation,
} from '../api/expenseApi.ts';
import { useAppDispatch } from '../store/store.ts';
import { useDismissibleError } from './useDismissibleError.ts';
import type {
  ExpenseCategory,
  ExpensePeriodPreset,
  ExpenseViewMode,
  MerchantRuleResponse,
  MonthlyTrendPoint,
  ReclassifyExpensesResponse,
  StatementSummaryResponse,
  UpdateExpenseTransactionRequest,
} from '../types/expense.types.ts';
import {
  buildExpenseYearGrid,
  computePeriodPresetRange,
  deriveAvailableExpenseYears,
  exportTransactionsCsv,
  formatMonthDateRange,
} from '../utils/expenseFormatters.ts';

const EMPTY_TREND: MonthlyTrendPoint[] = [];
const EMPTY_STATEMENTS: StatementSummaryResponse[] = [];
const EMPTY_RULES: MerchantRuleResponse[] = [];
const EXPENSE_TAGS = ['ExpenseStatus', 'ExpenseStatements', 'ExpenseRules', 'ExpenseAnalytics'] as const;

function firstQueryError(queries: { isError: boolean; error?: unknown }[]): string | null {
  const failed = queries.find((q) => q.isError);
  return failed ? getApiErrorMessage(failed.error, 'expenses.errors.loadFailed') : null;
}

export function useExpensesPage() {
  const { i18n } = useTranslation();
  const dispatch = useAppDispatch();
  const locale = i18n.language.startsWith('pl') ? 'pl-PL' : 'en-US';
  const lang = i18n.language.startsWith('pl') ? 'pl' : 'en';

  const [viewMode, setViewMode] = useState<ExpenseViewMode>('MONTH_DETAIL');
  const [selectedYear, setSelectedYear] = useState<number | null>(null);
  const [selectedMonthKey, setSelectedMonthKey] = useState<string | null>(null);
  const [preset, setPreset] = useState<ExpensePeriodPreset>('ALL');
  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');
  const [statementId, setStatementId] = useState('');
  const [selectedCategory, setSelectedCategory] = useState<ExpenseCategory | ''>('');
  const [reclassifyNotice, setReclassifyNotice] = useState<ReclassifyExpensesResponse | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [uploadOpen, setUploadOpen] = useState(false);

  const statusQuery = useGetExpenseStatusQuery();
  const statementsQuery = useGetExpenseStatementsQuery();
  const rulesQuery = useGetExpenseRulesQuery();
  const trendQuery = useGetExpenseAnalyticsQuery({ includeTransactions: false, lang });

  const status = statusQuery.data ?? null;
  const statements = statementsQuery.data ?? EMPTY_STATEMENTS;
  const rules = rulesQuery.data ?? EMPTY_RULES;
  const monthlyTrend = trendQuery.data?.monthlyTrend ?? EMPTY_TREND;

  const availableYears = useMemo(
    () => deriveAvailableExpenseYears(monthlyTrend, new Date().getFullYear()),
    [monthlyTrend]
  );
  const activeYear =
    selectedYear !== null && availableYears.includes(selectedYear) ? selectedYear : availableYears[0];
  const yearGrid = useMemo(
    () => buildExpenseYearGrid(monthlyTrend, activeYear, locale),
    [monthlyTrend, activeYear, locale]
  );

  const effectiveMonthKey = useMemo(() => {
    if (selectedMonthKey && selectedMonthKey.startsWith(`${activeYear}-`)) return selectedMonthKey;
    return yearGrid.months.filter((m) => m.hasData).at(-1)?.monthKey ?? null;
  }, [selectedMonthKey, activeYear, yearGrid.months]);

  const activeMonthCell = useMemo(
    () =>
      effectiveMonthKey
        ? (yearGrid.months.find((m) => m.monthKey === effectiveMonthKey) ?? null)
        : (yearGrid.months.at(-1) ?? null),
    [yearGrid.months, effectiveMonthKey]
  );

  const queryScope = useMemo(() => {
    if (viewMode === 'ANNUAL') {
      return { from: `${activeYear}-01-01`, to: `${activeYear}-12-31`, statementId: undefined };
    }
    if (viewMode === 'MONTH_DETAIL') {
      const [yr, mo] = (effectiveMonthKey ?? '').split('-').map(Number);
      if (Number.isFinite(yr) && mo >= 1 && mo <= 12) {
        const range = formatMonthDateRange(yr, mo - 1);
        return { from: range.from, to: range.to, statementId: undefined };
      }
      return { from: undefined, to: undefined, statementId: undefined };
    }
    return {
      from: fromDate || undefined,
      to: toDate || undefined,
      statementId: statementId || undefined,
    };
  }, [viewMode, activeYear, effectiveMonthKey, fromDate, toDate, statementId]);

  const trendSettled = trendQuery.isSuccess || trendQuery.isError;
  const analyticsQuery = useGetExpenseAnalyticsQuery(
    trendSettled ? { ...queryScope, includeTransactions: true, lang } : skipToken
  );
  const analytics = analyticsQuery.data ?? null;

  const [queryError, dismissQueryError] = useDismissibleError(
    firstQueryError([statusQuery, statementsQuery, rulesQuery, trendQuery, analyticsQuery])
  );
  const error = actionError ?? queryError;
  const dismissError = useCallback(() => {
    setActionError(null);
    dismissQueryError();
  }, [dismissQueryError]);

  const [reclassify, { isLoading: reclassifying }] = useReclassifyExpensesMutation();
  const [updateTransaction] = useUpdateExpenseTransactionMutation();
  const [deleteStatement] = useDeleteStatementMutation();
  const [deleteRule] = useDeleteMerchantRuleMutation();

  const reload = useCallback(() => {
    dispatch(baseApi.util.invalidateTags([...EXPENSE_TAGS]));
  }, [dispatch]);

  const selectPreset = (next: ExpensePeriodPreset) => {
    setPreset(next);
    const range = computePeriodPresetRange(next);
    setFromDate(range.from ?? '');
    setToDate(range.to ?? '');
  };
  const changeFromDate = (value: string) => {
    setPreset('ALL');
    setFromDate(value);
  };
  const changeToDate = (value: string) => {
    setPreset('ALL');
    setToDate(value);
  };

  const selectMonth = (monthIndex: number) => {
    setSelectedCategory('');
    setSelectedMonthKey(`${activeYear}-${String(monthIndex + 1).padStart(2, '0')}`);
    setViewMode('MONTH_DETAIL');
  };
  const switchYear = (year: number) => {
    setSelectedCategory('');
    setSelectedYear(year);
    setSelectedMonthKey(null);
  };
  const switchViewMode = (mode: ExpenseViewMode) => {
    setSelectedCategory('');
    setViewMode(mode);
  };
  const selectStatement = (id: string) => {
    setSelectedCategory('');
    setStatementId(id);
    if (id) setViewMode('CUSTOM');
  };
  const showCommittedMonth = (latestMonth?: string) => {
    if (latestMonth) {
      const year = Number(latestMonth.split('-')[0]);
      if (Number.isFinite(year)) setSelectedYear(year);
      setSelectedMonthKey(latestMonth);
      setViewMode('MONTH_DETAIL');
    }
  };

  const runReclassify = async () => {
    setActionError(null);
    setReclassifyNotice(null);
    try {
      setReclassifyNotice(await reclassify(queryScope).unwrap());
    } catch (err) {
      setActionError(getApiErrorMessage(err, 'expenses.errors.reclassifyFailed'));
    }
  };

  const updateExpenseTransaction = async (
    transactionId: string,
    payload: UpdateExpenseTransactionRequest
  ) => {
    try {
      await updateTransaction({ transactionId, payload }).unwrap();
    } catch (err) {
      setActionError(getApiErrorMessage(err, 'expenses.errors.updateFailed'));
      throw err;
    }
  };

  const removeStatement = async (id: string) => {
    try {
      await deleteStatement(id).unwrap();
      if (statementId === id) setStatementId('');
      if (statements.length <= 1) {
        setSelectedYear(null);
        setSelectedMonthKey(null);
      }
    } catch (err) {
      setActionError(getApiErrorMessage(err, 'expenses.errors.deleteFailed'));
    }
  };

  const removeRule = async (id: string) => {
    try {
      await deleteRule(id).unwrap();
    } catch (err) {
      setActionError(getApiErrorMessage(err, 'expenses.errors.deleteFailed'));
    }
  };

  const exportCsv = () => {
    if (!analytics?.transactions.length) return;
    const rows =
      selectedCategory && viewMode !== 'ANNUAL'
        ? analytics.transactions.filter((tx) => tx.category === selectedCategory)
        : analytics.transactions;
    const blob = new Blob([exportTransactionsCsv(rows)], { type: 'text/csv;charset=utf-8;' });
    const url = URL.createObjectURL(blob);
    const suffix =
      viewMode === 'MONTH_DETAIL' && effectiveMonthKey
        ? effectiveMonthKey
        : viewMode === 'ANNUAL'
          ? String(activeYear)
          : `${fromDate || 'all'}_${toDate || 'all'}`;
    const link = document.createElement('a');
    link.href = url;
    link.download = `expenses-${suffix}.csv`;
    document.body.appendChild(link);
    link.click();
    link.remove();
    URL.revokeObjectURL(url);
  };

  const currency = analytics?.baseCurrency || status?.baseCurrency || 'PLN';
  const hasAnyData = statements.length > 0 || (analytics?.transactions.length ?? 0) > 0;
  const isEmptyMonthCard =
    viewMode === 'MONTH_DETAIL' &&
    Boolean(activeMonthCell) &&
    !activeMonthCell?.hasData &&
    (analytics?.transactions.length ?? 0) === 0;
  const isRefreshing = [statusQuery, statementsQuery, rulesQuery, trendQuery, analyticsQuery].some(
    (q) => q.isFetching
  );

  return {
    locale,
    viewMode,
    activeYear,
    availableYears,
    yearGrid,
    activeMonthCell,
    preset,
    fromDate,
    toDate,
    statementId,
    selectedCategory,
    setSelectedCategory,
    status,
    statements,
    rules,
    analytics,
    currency,
    hasAnyData,
    isEmptyMonthCard,
    isRefreshing,
    reclassifying,
    reclassifyNotice,
    dismissReclassifyNotice: () => setReclassifyNotice(null),
    error,
    dismissError,
    uploadOpen,
    setUploadOpen,
    reload,
    selectPreset,
    changeFromDate,
    changeToDate,
    setStatementId,
    selectMonth,
    switchYear,
    switchViewMode,
    selectStatement,
    showCommittedMonth,
    runReclassify,
    updateExpenseTransaction,
    removeStatement,
    removeRule,
    exportCsv,
  };
}
