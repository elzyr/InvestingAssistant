import { useCallback, useEffect, useMemo } from 'react';
import { skipToken } from '@reduxjs/toolkit/query';
import { useTranslation } from 'react-i18next';
import { useAppDispatch, useAppSelector } from '../store/store.ts';
import { setActivePortfolioId } from '../store/slices/portfolio.slice.ts';
import { getApiErrorMessage } from '../api/baseApi.ts';
import { useDismissibleError } from './useDismissibleError.ts';
import {
  instrumentIdsOf,
  useCreatePortfolioMutation,
  useGetAnnualReportQuery,
  useGetInstrumentsByIdsQuery,
  useGetPortfoliosQuery,
  useGetTimelineQuery,
  useGetTransactionsQuery,
  useGetValuationQuery,
} from '../api/portfolioApi.ts';
import type { TaxMode, TimeframeOption } from '../types/dashboard.ts';
import type { InstrumentResponse } from '../types/instrument.ts';
import type { PortfolioResponse, TransactionResponse } from '../types/portfolio.ts';

const EMPTY_PORTFOLIOS: PortfolioResponse[] = [];
const EMPTY_TRANSACTIONS: TransactionResponse[] = [];
const EMPTY_INSTRUMENTS: Record<string, InstrumentResponse> = {};

export interface ActivePortfolioDataOptions {
  taxMode?: TaxMode;
  timeframe?: TimeframeOption;
  reportYear?: number;
  skipValuation?: boolean;
  skipTimeline?: boolean;
  skipTransactions?: boolean;
}

export function useActivePortfolioData(options?: ActivePortfolioDataOptions) {
  const { t } = useTranslation();
  const dispatch = useAppDispatch();
  const taxMode: TaxMode = options?.taxMode ?? 'NETTO';
  const timeframe: TimeframeOption = options?.timeframe ?? 'YTD';
  const reportYear = options?.reportYear;
  const selectedPortfolioId = useAppSelector((state) => state.portfolio.activePortfolioId);
  const user = useAppSelector((state) => state.auth.user);

  const portfoliosQuery = useGetPortfoliosQuery();
  const portfolios = portfoliosQuery.data ?? EMPTY_PORTFOLIOS;
  const activePortfolio =
    portfolios.find((p) => p.id === selectedPortfolioId) ?? portfolios[0] ?? null;
  const activePortfolioId = activePortfolio?.id ?? null;
  const baseCurrency = activePortfolio?.baseCurrency ?? user?.baseCurrency ?? 'PLN';

  const [createPortfolio, createDefault] = useCreatePortfolioMutation({
    fixedCacheKey: 'create-default-portfolio',
  });
  const userBaseCurrency = user?.baseCurrency ?? 'PLN';
  const defaultPortfolioName = t('common.defaultPortfolioName');
  const canCreateDefault = createDefault.isUninitialized;
  useEffect(() => {
    if (!portfoliosQuery.isSuccess || portfoliosQuery.isFetching || portfolios.length > 0 || !canCreateDefault) {
      return;
    }
    void createPortfolio({ name: defaultPortfolioName, baseCurrency: userBaseCurrency });
  }, [
    portfoliosQuery.isSuccess,
    portfoliosQuery.isFetching,
    portfolios.length,
    canCreateDefault,
    createPortfolio,
    defaultPortfolioName,
    userBaseCurrency,
  ]);

  const valuationArg =
    activePortfolioId && !options?.skipValuation ? { portfolioId: activePortfolioId, taxMode } : skipToken;
  const timelineArg =
    activePortfolioId && !options?.skipTimeline
      ? { portfolioId: activePortfolioId, timeframe, taxMode }
      : skipToken;
  const reportArg =
    activePortfolioId && reportYear != null
      ? { portfolioId: activePortfolioId, year: reportYear, taxMode }
      : skipToken;
  const transactionsArg = activePortfolioId && !options?.skipTransactions ? activePortfolioId : skipToken;

  const valuationQuery = useGetValuationQuery(valuationArg);
  const timelineQuery = useGetTimelineQuery(timelineArg);
  const reportQuery = useGetAnnualReportQuery(reportArg);
  const transactionsQuery = useGetTransactionsQuery(transactionsArg);

  const transactions = transactionsQuery.currentData ?? EMPTY_TRANSACTIONS;
  const instrumentIds = useMemo(() => instrumentIdsOf(transactions), [transactions]);
  const instrumentsQuery = useGetInstrumentsByIdsQuery(instrumentIds.length > 0 ? instrumentIds : skipToken);
  const instruments = useMemo(() => {
    if (!instrumentsQuery.data) return EMPTY_INSTRUMENTS;
    return Object.fromEntries(instrumentsQuery.data.map((inst) => [inst.id, inst]));
  }, [instrumentsQuery.data]);

  const valuation = valuationQuery.currentData ?? null;
  const staleTimeline = timelineQuery.data;
  const timeline =
    timelineQuery.currentData ??
    (staleTimeline?.portfolioId === activePortfolioId && staleTimeline?.taxMode === taxMode
      ? staleTimeline
      : null);
  const report = reportQuery.currentData ?? null;

  const rawError = [
    portfoliosQuery,
    valuationQuery,
    timelineQuery,
    reportQuery,
    transactionsQuery,
    instrumentsQuery,
    createDefault,
  ].find((query) => query.isError)?.error;
  const [error, dismissError] = useDismissibleError(
    rawError ? getApiErrorMessage(rawError, 'errors.generalError') : null,
    rawError
  );

  const selectPortfolio = useCallback(
    (id: string) => {
      dispatch(setActivePortfolioId(id));
    },
    [dispatch]
  );

  const refetchPortfolios = portfoliosQuery.refetch;
  const refetchValuation = valuationQuery.refetch;
  const refetchTimeline = timelineQuery.refetch;
  const refetchReport = reportQuery.refetch;
  const refetchTransactions = transactionsQuery.refetch;
  const refetchInstruments = instrumentsQuery.refetch;
  const resetCreateDefault = createDefault.reset;
  const hasInstruments = instrumentIds.length > 0;
  const hasValuation = valuationArg !== skipToken;
  const hasTimeline = timelineArg !== skipToken;
  const hasReport = reportArg !== skipToken;
  const hasTransactions = transactionsArg !== skipToken;
  const refreshData = useCallback(() => {
    if (!activePortfolioId) {
      resetCreateDefault();
      void refetchPortfolios();
      return;
    }
    if (hasTransactions) void refetchTransactions();
    if (hasInstruments) void refetchInstruments();
    if (hasValuation) void refetchValuation();
    if (hasTimeline) void refetchTimeline();
    if (hasReport) void refetchReport();
  }, [
    activePortfolioId,
    hasTransactions,
    hasInstruments,
    hasValuation,
    hasTimeline,
    hasReport,
    resetCreateDefault,
    refetchPortfolios,
    refetchTransactions,
    refetchInstruments,
    refetchValuation,
    refetchTimeline,
    refetchReport,
  ]);

  return {
    portfolios,
    activePortfolio,
    activePortfolioId,
    valuation,
    timeline,
    report,
    transactions,
    instruments,
    baseCurrency,
    loading:
      portfoliosQuery.isFetching ||
      valuationQuery.isFetching ||
      timelineQuery.isFetching ||
      reportQuery.isFetching ||
      createDefault.isLoading,
    error,
    dismissError,
    selectPortfolio,
    refreshData,
  };
}
