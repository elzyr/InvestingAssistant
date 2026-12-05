import type { Currency } from './auth.ts';
import type { InstrumentType } from './instrument.ts';

export type TransactionType = 'BUY' | 'SELL' | 'DIVIDEND';

export interface CreatePortfolioRequest {
  name: string;
  description?: string;
  baseCurrency: Currency;
}

export interface PortfolioResponse {
  id: string;
  userId: string;
  name: string;
  description?: string;
  baseCurrency: Currency;
  createdAt: string;
}

export interface CreateTransactionRequest {
  instrumentId: string;
  transactionType: TransactionType;
  price: number;
  quantity: number;
  commission: number;
  currency: Currency;
  executedAt?: string;
  seriesName?: string;
  bondRate?: number;
  bondMargin?: number;
  termMonths?: number;
  baseAmount?: number;
  exchangeRateToBase?: number;
  withholdingTaxPct?: number;
  fxFeePct?: number;
}

export interface TransactionResponse {
  id: string;
  instrumentId: string;
  transactionType: TransactionType;
  quantity: number;
  price: number;
  commission: number;
  currency: Currency;
  exchangeRate: number;
  exchangeRateToBase?: number;
  withholdingTaxPct?: number;
  fxFeePct?: number;
  executedAt: string;
  seriesName?: string;
  bondRate?: number;
  bondMargin?: number;
  termMonths?: number;
  baseAmount?: number;
}

export interface PortfolioTransferPayload {
  version: number;
  portfolio: {
    name: string;
    description?: string | null;
    baseCurrency: Currency;
  };
  instruments?: {
    symbol: string;
    name: string;
    type: InstrumentType;
    currency: Currency;
    assetCategory?: string | null;
  }[];
  transactions: {
    instrumentSymbol: string;
    transactionType: TransactionType;
    quantity: number;
    price: number;
    commission: number;
    currency: Currency;
    exchangeRate?: number | null;
    baseAmount?: number | null;
    exchangeRateToBase?: number | null;
    executedAt?: string | null;
    seriesName?: string | null;
    bondRate?: number | null;
    bondMargin?: number | null;
    termMonths?: number | null;
    withholdingTaxPct?: number | null;
    fxFeePct?: number | null;
  }[];
}
