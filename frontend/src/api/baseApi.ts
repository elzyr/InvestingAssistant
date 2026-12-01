import { createApi } from '@reduxjs/toolkit/query/react';
import type { BaseQueryFn } from '@reduxjs/toolkit/query';
import axios, { type AxiosRequestConfig } from 'axios';
import apiClient, { extractApiErrorMessage } from './client.ts';

export interface ApiRequest {
  url: string;
  method?: AxiosRequestConfig['method'];
  data?: unknown;
  params?: unknown;
  timeout?: number;
  headers?: AxiosRequestConfig['headers'];
  errorKey?: string;
}

export interface ApiError {
  status?: number;
  message: string;
}

export const axiosBaseQuery =
  (): BaseQueryFn<ApiRequest, unknown, ApiError> =>
  async ({ url, method = 'GET', data, params, timeout, headers, errorKey }, { signal }) => {
    try {
      const response = await apiClient.request({ url, method, data, params, timeout, headers, signal });
      return { data: response.data };
    } catch (error: unknown) {
      return {
        error: {
          status: axios.isAxiosError(error) ? error.response?.status : undefined,
          message: extractApiErrorMessage(error, errorKey ?? 'errors.generalError', true),
        },
      };
    }
  };

export function getApiErrorMessage(error: unknown, fallback: string): string {
  if (typeof error === 'string') return error;
  if (error && typeof error === 'object' && 'message' in error && typeof error.message === 'string') {
    return error.message;
  }
  return fallback;
}

export const baseApi = createApi({
  reducerPath: 'api',
  baseQuery: axiosBaseQuery(),
  keepUnusedDataFor: 60,
  refetchOnFocus: false,
  refetchOnReconnect: false,
  tagTypes: [
    'Portfolios',
    'Valuation',
    'Timeline',
    'Transactions',
    'Instruments',
    'AnnualReport',
    'PortfolioStats',
    'Projection',
    'ExpenseStatus',
    'ExpenseStatements',
    'ExpenseRules',
    'ExpenseAnalytics',
  ],
  endpoints: () => ({}),
});
