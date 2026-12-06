import { useState, useMemo } from 'react';
import { skipToken } from '@reduxjs/toolkit/query';
import { useTranslation } from 'react-i18next';
import { Loader2 } from 'lucide-react';
import { useActivePortfolio } from '../hooks/useActivePortfolio.ts';
import { useDismissibleError } from '../hooks/useDismissibleError.ts';
import { useLastValueFor } from '../hooks/useLastValueFor.ts';
import { getApiErrorMessage } from '../api/baseApi.ts';
import {
  instrumentIdsOf,
  useGetBondFamiliesQuery,
  useGetInstrumentsByIdsQuery,
  useGetTimelineQuery,
  useGetTransactionsQuery,
  useGetValuationQuery,
  useImportPortfolioMutation,
  useLazyExportPortfolioQuery,
} from '../api/portfolioApi.ts';
import {
  downloadPortfolioJson,
  MAX_PORTFOLIO_IMPORT_BYTES,
  parsePortfolioTransferJson,
} from '../utils/portfolioTransfer.ts';
import { ErrorBanner } from '../components/common/ErrorBanner.tsx';
import { ToastBanner } from '../components/common/ToastBanner.tsx';
import { TransactionModal } from '../components/portfolio/TransactionModal.tsx';
import { CreatePortfolioModal } from '../components/portfolio/CreatePortfolioModal.tsx';
import { TransactionHistoryModal } from '../components/portfolio/TransactionHistoryModal.tsx';
import { DashboardHeader } from '../components/dashboard/DashboardHeader.tsx';
import { KpiGrid } from '../components/dashboard/KpiGrid.tsx';
import { PortfolioChart } from '../components/dashboard/PortfolioChart.tsx';
import { usePortfolioProjection } from '../components/dashboard/usePortfolioProjection.ts';
import { FilterBar } from '../components/dashboard/FilterBar.tsx';
import { PositionsTable } from '../components/dashboard/PositionsTable.tsx';
import {
  formatTimelineChartPoints,
  sliceTimelineByTimeframe,
  formatValuationPositions,
  formatValuationSummary,
} from '../utils/valuationFormatters.ts';
import type {
  TaxMode,
  TimeframeOption,
  ChartMetricMode,
  AssetFilterType,
  SortOption,
  Position,
} from '../types/dashboard.ts';
import type { InstrumentResponse } from '../types/instrument.ts';
import type { TransactionResponse } from '../types/portfolio.ts';

const EMPTY_TRANSACTIONS: TransactionResponse[] = [];
const EMPTY_INSTRUMENTS: Record<string, InstrumentResponse> = {};

const SORTERS: Record<SortOption, (a: Position, b: Position) => number> = {
  value: (a, b) => b.valueBase - a.valueBase,
  share: (a, b) => b.sharePercent - a.sharePercent,
  profit: (a, b) => b.profitPct - a.profitPct,
  name: (a, b) => a.ticker.localeCompare(b.ticker),
  xirr: (a, b) =>
    a.xirr != null && b.xirr != null
      ? b.xirr - a.xirr
      : Number(a.xirr == null) - Number(b.xirr == null) || b.sharePercent - a.sharePercent,
};

export const DashboardPage = () => {
  const { t, i18n } = useTranslation();

  const [txModalState, setTxModalState] = useState<TransactionResponse | 'new' | null>(null);
  const [isCreatePortfolioOpen, setIsCreatePortfolioOpen] = useState(false);
  const [isHistoryOpen, setIsHistoryOpen] = useState(false);
  const [taxMode, setTaxMode] = useState<TaxMode>('NETTO');
  const [timeframe, setTimeframe] = useState<TimeframeOption>('YTD');
  const [metricMode, setMetricMode] = useState<ChartMetricMode>('PLN');
  const [searchQuery, setSearchQuery] = useState('');
  const [activeFilter, setActiveFilter] = useState<AssetFilterType>('ALL');
  const [sortBy, setSortBy] = useState<SortOption>('value');
  const [transferError, setTransferError] = useState<string | null>(null);
  const [toastMessage, setToastMessage] = useState<string | null>(null);

  const [triggerExport, { isFetching: exporting }] = useLazyExportPortfolioQuery();
  const [importPortfolio, { isLoading: importing }] = useImportPortfolioMutation();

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

  const valuationQuery = useGetValuationQuery(
    activePortfolioId ? { portfolioId: activePortfolioId, taxMode } : skipToken
  );
  const timelineQuery = useGetTimelineQuery(
    activePortfolioId ? { portfolioId: activePortfolioId, timeframe: 'MAX', taxMode } : skipToken
  );
  const transactionsQuery = useGetTransactionsQuery(activePortfolioId ?? skipToken);
  const transactions = transactionsQuery.currentData ?? EMPTY_TRANSACTIONS;
  const instrumentIds = useMemo(() => instrumentIdsOf(transactions), [transactions]);
  const instrumentsQuery = useGetInstrumentsByIdsQuery(
    instrumentIds.length > 0 ? instrumentIds : skipToken
  );
  const instruments = useMemo(() => {
    if (!instrumentsQuery.data) return EMPTY_INSTRUMENTS;
    return Object.fromEntries(instrumentsQuery.data.map((inst) => [inst.id, inst]));
  }, [instrumentsQuery.data]);

  const valuation = valuationQuery.currentData ?? null;
  const timeline =
    useLastValueFor(
      activePortfolioId ? `${activePortfolioId}:${taxMode}` : null,
      timelineQuery.currentData
    ) ?? null;

  const rawError =
    portfolioError ??
    [valuationQuery, timelineQuery, transactionsQuery, instrumentsQuery].find((q) => q.isError)
      ?.error;
  const [error, dismissError] = useDismissibleError(
    rawError ? getApiErrorMessage(rawError, 'errors.generalError') : null,
    rawError
  );

  const bondFamilies = useGetBondFamiliesQuery().data;
  const dashboardPositions = useMemo(
    () => formatValuationPositions(valuation, t, i18n.language, bondFamilies),
    [valuation, t, i18n.language, bondFamilies]
  );

  const dashboardSummary = useMemo(
    () => formatValuationSummary(valuation, t),
    [valuation, t]
  );

  const historicalPoints = useMemo(
    () => formatTimelineChartPoints(sliceTimelineByTimeframe(timeline, timeframe), t, i18n.language),
    [timeline, timeframe, t, i18n.language]
  );

  const {
    chartData,
    projection,
    projectionError,
    dismissProjectionError,
    refetchProjection,
  } = usePortfolioProjection(activePortfolioId, taxMode, historicalPoints, i18n.language);

  const filteredPositions = useMemo(() => {
    const query = searchQuery.toLowerCase();
    return dashboardPositions
      .filter(
        (pos) =>
          (pos.ticker.toLowerCase().includes(query) || pos.name.toLowerCase().includes(query)) &&
          (activeFilter === 'ALL' || pos.type === activeFilter)
      )
      .sort(SORTERS[sortBy]);
  }, [dashboardPositions, searchQuery, activeFilter, sortBy]);

  const handleRefresh = () => {
    if (!activePortfolioId) {
      void refetchPortfolios();
      return;
    }
    [transactionsQuery, instrumentsQuery, valuationQuery, timelineQuery].forEach(
      (q) => !q.isUninitialized && void q.refetch()
    );
    refetchProjection();
  };

  const handleExportPortfolio = async () => {
    if (!activePortfolioId) return;
    setTransferError(null);
    try {
      const payload = await triggerExport(activePortfolioId).unwrap();
      downloadPortfolioJson(payload, activePortfolio?.name);
      setToastMessage(t('dashboard.toast.portfolioExported'));
    } catch (err: unknown) {
      setTransferError(getApiErrorMessage(err, t('errors.exportPortfolio')));
    }
  };

  const handleImportPortfolio = async (file: File) => {
    setTransferError(null);
    if (file.size > MAX_PORTFOLIO_IMPORT_BYTES) {
      setTransferError(t('errors.importFileTooLarge'));
      return;
    }
    try {
      const parsed = parsePortfolioTransferJson(await file.text());
      if (!parsed) {
        setTransferError(t('errors.importInvalidFile'));
        return;
      }
      const imported = await importPortfolio(parsed).unwrap();
      selectPortfolio(imported.id);
      setToastMessage(t('dashboard.toast.portfolioImported'));
    } catch (err: unknown) {
      setTransferError(getApiErrorMessage(err, t('errors.importPortfolio')));
    }
  };

  const editingTx = txModalState && txModalState !== 'new' ? txModalState : null;
  const isInitialLoading =
    (portfolios.length === 0 && portfoliosFetching) ||
    (Boolean(activePortfolioId) &&
      !valuation &&
      (valuationQuery.isLoading || valuationQuery.isFetching));

  return (
    <div className="w-full max-w-[1920px] mx-auto px-6 lg:px-8 py-6 space-y-4">
      <DashboardHeader
        positionCount={dashboardSummary.positionCount}
        portfolios={portfolios}
        activePortfolioId={activePortfolioId}
        loading={portfoliosFetching || valuationQuery.isFetching || timelineQuery.isFetching}
        transferring={exporting || importing}
        taxMode={taxMode}
        onTaxModeChange={setTaxMode}
        onSelectPortfolio={selectPortfolio}
        onCreatePortfolio={() => setIsCreatePortfolioOpen(true)}
        onExportPortfolio={() => void handleExportPortfolio()}
        onImportPortfolio={(file) => void handleImportPortfolio(file)}
        onRefresh={handleRefresh}
        onAddTransaction={() => {
          if (activePortfolioId) setTxModalState('new');
        }}
        onOpenTransactionHistory={() => {
          if (activePortfolioId) setIsHistoryOpen(true);
        }}
      />

      <ErrorBanner
        error={transferError ?? error ?? projectionError}
        onDismiss={() => {
          setTransferError(null);
          dismissError();
          dismissProjectionError();
        }}
      />

      <ToastBanner message={toastMessage} onDismiss={() => setToastMessage(null)} />

      {valuation?.positions?.some(
        (p) => p.isPriceUnavailable || p.isPriceStale || p.isCpiUnavailable
      ) && (
        <div
          role="status"
          className="mb-4 rounded-xl border border-amber-500/40 bg-amber-500/10 px-4 py-2.5 text-sm text-amber-200"
        >
          {t('dashboard.marketDataDegraded')}
        </div>
      )}

      {isInitialLoading ? (
        <div
          role="status"
          aria-live="polite"
          className="bg-zinc-900/40 border border-zinc-800/80 rounded-xl p-12 text-center flex flex-col items-center justify-center"
        >
          <Loader2 className="w-8 h-8 text-emerald-400 animate-spin mb-3" aria-hidden="true" />
          <span className="text-sm text-zinc-300">{t('dashboard.loading')}</span>
        </div>
      ) : (
        <>
          <KpiGrid summary={dashboardSummary} />

          <PortfolioChart
            data={chartData}
            baseCurrency={baseCurrency}
            taxMode={taxMode}
            timeframe={timeframe}
            onTimeframeChange={setTimeframe}
            metricMode={metricMode}
            onMetricModeChange={setMetricMode}
            projection={projection}
          />

          <FilterBar
            searchQuery={searchQuery}
            onSearchChange={setSearchQuery}
            activeFilter={activeFilter}
            onFilterChange={setActiveFilter}
            sortBy={sortBy}
            onSortChange={setSortBy}
          />

          <PositionsTable
            positions={filteredPositions}
            taxMode={taxMode}
            onAddTransaction={activePortfolioId ? () => setTxModalState('new') : undefined}
            onEditTransaction={(txId) => {
              const tx = transactions.find((t) => t.id === txId);
              if (tx) setTxModalState(tx);
            }}
          />
        </>
      )}

      {activePortfolioId && (
        <>
          <TransactionModal
            isOpen={txModalState !== null}
            onClose={() => setTxModalState(null)}
            onSuccess={(action) => {
              const key =
                action === 'create'
                  ? 'dashboard.toast.transactionSaved'
                  : action === 'update'
                  ? 'dashboard.toast.transactionUpdated'
                  : 'dashboard.toast.transactionDeleted';
              setToastMessage(t(key));
            }}
            portfolioId={activePortfolioId}
            defaultCurrency={baseCurrency}
            transaction={editingTx}
            instrument={editingTx ? instruments[editingTx.instrumentId] : undefined}
          />

          <TransactionHistoryModal
            isOpen={isHistoryOpen}
            onClose={() => setIsHistoryOpen(false)}
            portfolioId={activePortfolioId}
            transactions={transactions}
            instruments={instruments}
            baseCurrency={baseCurrency}
            onEditTransaction={(tx) => setTxModalState(tx)}
          />
        </>
      )}

      <CreatePortfolioModal
        isOpen={isCreatePortfolioOpen}
        onClose={() => setIsCreatePortfolioOpen(false)}
        defaultCurrency={baseCurrency}
      />
    </div>
  );
};
