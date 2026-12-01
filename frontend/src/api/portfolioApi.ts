import { baseApi, type ApiError } from './baseApi.ts';
import type {
  CreatePortfolioRequest,
  CreateTransactionRequest,
  PortfolioResponse,
  TransactionResponse,
} from '../types/portfolio.ts';
import type {
  AnnualReportResponse,
  PortfolioTimelineResponse,
  PortfolioValuationResponse,
  ProjectionRequestPayload,
  ProjectionResponse,
} from '../types/valuation.types.ts';
import type { TaxMode, TimeframeOption } from '../types/dashboard.ts';
import type { InstrumentResponse } from '../types/instrument.ts';
import type { HoldingItem, PortfolioStatsResponse } from '../types/analytics.types.ts';

const INSTRUMENT_ID_BATCH = 100;

export function instrumentIdsOf(transactions: TransactionResponse[]): string[] {
  return [...new Set(transactions.map((tx) => tx.instrumentId))].sort();
}

const portfolioTags = (portfolioId: string) =>
  (['Valuation', 'Timeline', 'Transactions', 'AnnualReport', 'PortfolioStats', 'Projection'] as const).map(
    (type) => ({ type, id: portfolioId })
  );

export const portfolioApi = baseApi.injectEndpoints({
  endpoints: (build) => ({
    getPortfolios: build.query<PortfolioResponse[], void>({
      query: () => ({ url: '/api/portfolios', errorKey: 'errors.fetchPortfolios' }),
      providesTags: ['Portfolios'],
    }),
    getValuation: build.query<PortfolioValuationResponse, { portfolioId: string; taxMode: TaxMode }>({
      query: ({ portfolioId, taxMode }) => ({
        url: `/api/portfolios/${portfolioId}/valuation`,
        params: { taxMode },
        errorKey: 'errors.fetchPositions',
      }),
      providesTags: (_r, _e, { portfolioId }) => [{ type: 'Valuation', id: portfolioId }],
    }),
    getTimeline: build.query<
      PortfolioTimelineResponse,
      { portfolioId: string; timeframe: TimeframeOption; taxMode: TaxMode }
    >({
      query: ({ portfolioId, timeframe, taxMode }) => ({
        url: `/api/portfolios/${portfolioId}/timeline`,
        params: { timeframe, taxMode },
        errorKey: 'errors.fetchPositions',
      }),
      providesTags: (_r, _e, { portfolioId }) => [{ type: 'Timeline', id: portfolioId }],
    }),
    getTransactions: build.query<TransactionResponse[], string>({
      query: (portfolioId) => ({
        url: `/api/portfolios/${portfolioId}/transactions`,
        errorKey: 'errors.fetchTransactions',
      }),
      providesTags: (_r, _e, portfolioId) => [{ type: 'Transactions', id: portfolioId }],
    }),
    getInstrumentsByIds: build.query<InstrumentResponse[], string[]>({
      queryFn: async (ids, _api, _extra, baseQuery) => {
        const batches = [];
        for (let i = 0; i < ids.length; i += INSTRUMENT_ID_BATCH) {
          batches.push(
            baseQuery({
              url: '/api/instruments',
              params: { ids: ids.slice(i, i + INSTRUMENT_ID_BATCH).join(',') },
              errorKey: 'errors.generalError',
            })
          );
        }
        const results = await Promise.all(batches);
        const failed = results.find((r) => r.error);
        if (failed?.error) return { error: failed.error as ApiError };
        return { data: results.flatMap((r) => r.data as InstrumentResponse[]) };
      },
      providesTags: ['Instruments'],
    }),
    getAnnualReport: build.query<
      AnnualReportResponse,
      { portfolioId: string; year: number; taxMode: TaxMode }
    >({
      query: ({ portfolioId, year, taxMode }) => ({
        url: `/api/portfolios/${portfolioId}/reports/${year}`,
        params: { taxMode },
        errorKey: 'errors.generalError',
      }),
      providesTags: (_r, _e, { portfolioId }) => [{ type: 'AnnualReport', id: portfolioId }],
    }),
    getPortfolioStats: build.query<
      PortfolioStatsResponse,
      { portfolioId: string; holdings: HoldingItem[]; baseCurrency: string }
    >({
      query: ({ holdings, baseCurrency }) => ({
        url: '/api/market/analytics/portfolio-stats',
        method: 'POST',
        data: { holdings, baseCurrency },
        errorKey: 'errors.generalError',
      }),
      serializeQueryArgs: ({ endpointName, queryArgs: { portfolioId, baseCurrency, holdings } }) => {
        const total = holdings.reduce((sum, h) => sum + (h.value ?? 0), 0) || 1;
        const weights = holdings
          .map((h) => `${h.symbol}:${Math.round(((h.value ?? 0) / total) * 1000)}`)
          .sort()
          .join('|');
        return `${endpointName}|${portfolioId}|${baseCurrency}|${weights}`;
      },
      providesTags: (_r, _e, { portfolioId }) => [{ type: 'PortfolioStats', id: portfolioId }],
    }),
    getProjection: build.query<
      ProjectionResponse,
      { portfolioId: string; request: ProjectionRequestPayload }
    >({
      query: ({ portfolioId, request }) => ({
        url: `/api/portfolios/${portfolioId}/projection`,
        method: 'POST',
        data: request,
        errorKey: 'errors.generalError',
      }),
      providesTags: (_r, _e, { portfolioId }) => [{ type: 'Projection', id: portfolioId }],
    }),
    createPortfolio: build.mutation<PortfolioResponse, CreatePortfolioRequest>({
      query: (data) => ({
        url: '/api/portfolios',
        method: 'POST',
        data,
        errorKey: 'errors.createPortfolio',
      }),
      invalidatesTags: ['Portfolios'],
    }),
    createTransaction: build.mutation<
      TransactionResponse,
      { portfolioId: string; request: CreateTransactionRequest }
    >({
      query: ({ portfolioId, request }) => ({
        url: `/api/portfolios/${portfolioId}/transactions`,
        method: 'POST',
        data: request,
        errorKey: 'errors.saveTransaction',
      }),
      invalidatesTags: (_r, _e, { portfolioId }) => portfolioTags(portfolioId),
    }),
    updateTransaction: build.mutation<
      TransactionResponse,
      { portfolioId: string; transactionId: string; request: CreateTransactionRequest }
    >({
      query: ({ portfolioId, transactionId, request }) => ({
        url: `/api/portfolios/${portfolioId}/transactions/${transactionId}`,
        method: 'PUT',
        data: request,
        errorKey: 'errors.updateTransaction',
      }),
      invalidatesTags: (_r, _e, { portfolioId }) => portfolioTags(portfolioId),
    }),
    deleteTransaction: build.mutation<void, { portfolioId: string; transactionId: string }>({
      query: ({ portfolioId, transactionId }) => ({
        url: `/api/portfolios/${portfolioId}/transactions/${transactionId}`,
        method: 'DELETE',
        errorKey: 'errors.deleteTransaction',
      }),
      invalidatesTags: (_r, _e, { portfolioId }) => portfolioTags(portfolioId),
    }),
  }),
});

export const {
  useGetPortfoliosQuery,
  useGetValuationQuery,
  useGetTimelineQuery,
  useGetTransactionsQuery,
  useGetInstrumentsByIdsQuery,
  useGetAnnualReportQuery,
  useGetPortfolioStatsQuery,
  useGetProjectionQuery,
  useCreatePortfolioMutation,
  useCreateTransactionMutation,
  useUpdateTransactionMutation,
  useDeleteTransactionMutation,
} = portfolioApi;
