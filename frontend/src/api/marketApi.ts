import { baseApi } from './baseApi.ts';
import type { InstrumentResponse } from '../types/instrument.ts';

interface PriceQuote {
  symbol: string;
  price: number | null;
  previousClose?: number;
  change?: number;
  changePercent?: number;
  currency: string;
  source: string;
  isUnavailable?: boolean;
}

export const marketApi = baseApi.injectEndpoints({
  endpoints: (build) => ({
    // Short queries browse the local catalog; longer ones discover from the market provider.
    findInstruments: build.query<InstrumentResponse[], string>({
      query: (search) =>
        search.length >= 2
          ? {
              url: '/api/instruments/discover',
              method: 'POST',
              params: { search },
              errorKey: 'transactionModal.errorLoadingInstruments',
            }
          : {
              url: '/api/instruments',
              params: search ? { search } : {},
              errorKey: 'transactionModal.errorLoadingInstruments',
            },
    }),
    getPrice: build.query<PriceQuote, string>({
      query: (symbol) => ({
        url: `/api/market/prices/${encodeURIComponent(symbol)}`,
        errorKey: 'errors.generalError',
      }),
    }),
  }),
});

export const { useFindInstrumentsQuery, useLazyGetPriceQuery } = marketApi;
