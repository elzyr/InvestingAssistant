import { baseApi } from './baseApi.ts';
import type {
  BankProfile,
  CommitStatementRequest,
  ExpenseAnalyticsResponse,
  ExpenseCategory,
  ExpenseStatusResponse,
  ExpenseTransactionResponse,
  MerchantRuleResponse,
  ReclassifyExpensesRequest,
  ReclassifyExpensesResponse,
  StatementPreviewResponse,
  StatementSummaryResponse,
  UpdateExpenseTransactionRequest,
} from '../types/expense.types.ts';

const LONG_TIMEOUT_MS = 180_000;

export interface ExpenseAnalyticsParams {
  from?: string;
  to?: string;
  statementId?: string;
  category?: ExpenseCategory;
  includeTransactions?: boolean;
  lang?: string;
}

export interface PreviewStatementArgs {
  file: File;
  bankProfile?: BankProfile;
  useAi?: boolean;
  accountLabel?: string;
}

function buildPreviewForm({ file, bankProfile, useAi, accountLabel }: PreviewStatementArgs): FormData {
  const formData = new FormData();
  formData.append('file', file);
  if (bankProfile) formData.append('bankProfile', bankProfile);
  if (useAi !== undefined) formData.append('useAi', String(useAi));
  if (accountLabel?.trim()) formData.append('accountLabel', accountLabel.trim());
  return formData;
}

export const expenseApi = baseApi.injectEndpoints({
  endpoints: (build) => ({
    getExpenseStatus: build.query<ExpenseStatusResponse, void>({
      query: () => ({ url: '/api/expenses/status', errorKey: 'expenses.errors.loadFailed' }),
      providesTags: ['ExpenseStatus'],
    }),
    getExpenseStatements: build.query<StatementSummaryResponse[], void>({
      query: () => ({ url: '/api/expenses/statements', errorKey: 'expenses.errors.loadFailed' }),
      providesTags: ['ExpenseStatements'],
    }),
    getExpenseRules: build.query<MerchantRuleResponse[], void>({
      query: () => ({ url: '/api/expenses/rules', errorKey: 'expenses.errors.loadFailed' }),
      providesTags: ['ExpenseRules'],
    }),
    getExpenseAnalytics: build.query<ExpenseAnalyticsResponse, ExpenseAnalyticsParams>({
      query: (params) => ({
        url: '/api/expenses/analytics',
        params,
        errorKey: 'expenses.errors.loadFailed',
      }),
      providesTags: ['ExpenseAnalytics'],
    }),
    previewStatement: build.mutation<StatementPreviewResponse, PreviewStatementArgs>({
      query: (args) => ({
        url: '/api/expenses/statements/preview',
        method: 'POST',
        data: buildPreviewForm(args),
        headers: { 'Content-Type': undefined },
        timeout: LONG_TIMEOUT_MS,
        errorKey: 'expenses.errors.previewFailed',
      }),
    }),
    commitStatement: build.mutation<StatementSummaryResponse, CommitStatementRequest>({
      query: (data) => ({
        url: '/api/expenses/statements/commit',
        method: 'POST',
        data,
        errorKey: 'expenses.errors.commitFailed',
      }),
      invalidatesTags: ['ExpenseStatements', 'ExpenseRules', 'ExpenseAnalytics'],
    }),
    deleteStatement: build.mutation<void, string>({
      query: (id) => ({
        url: `/api/expenses/statements/${id}`,
        method: 'DELETE',
        errorKey: 'expenses.errors.deleteFailed',
      }),
      invalidatesTags: ['ExpenseStatements', 'ExpenseAnalytics'],
    }),
    updateExpenseTransaction: build.mutation<
      ExpenseTransactionResponse,
      { transactionId: string; payload: UpdateExpenseTransactionRequest }
    >({
      query: ({ transactionId, payload }) => ({
        url: `/api/expenses/transactions/${transactionId}`,
        method: 'PATCH',
        data: payload,
        errorKey: 'expenses.errors.updateFailed',
      }),
      invalidatesTags: ['ExpenseAnalytics', 'ExpenseRules'],
    }),
    deleteMerchantRule: build.mutation<void, string>({
      query: (id) => ({
        url: `/api/expenses/rules/${id}`,
        method: 'DELETE',
        errorKey: 'expenses.errors.deleteFailed',
      }),
      invalidatesTags: ['ExpenseRules'],
    }),
    reclassifyExpenses: build.mutation<ReclassifyExpensesResponse, ReclassifyExpensesRequest>({
      query: (data) => ({
        url: '/api/expenses/reclassify',
        method: 'POST',
        data,
        timeout: LONG_TIMEOUT_MS,
        errorKey: 'expenses.errors.reclassifyFailed',
      }),
      invalidatesTags: ['ExpenseAnalytics', 'ExpenseRules'],
    }),
  }),
});

export const {
  useGetExpenseStatusQuery,
  useGetExpenseStatementsQuery,
  useGetExpenseRulesQuery,
  useGetExpenseAnalyticsQuery,
  usePreviewStatementMutation,
  useCommitStatementMutation,
  useDeleteStatementMutation,
  useUpdateExpenseTransactionMutation,
  useDeleteMerchantRuleMutation,
  useReclassifyExpensesMutation,
} = expenseApi;
