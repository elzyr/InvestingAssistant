import type { Currency } from './auth.ts';

export type InstrumentType = 'STOCK' | 'ETF' | 'BOND';

export interface InstrumentResponse {
  id: string;
  symbol: string;
  name: string;
  type: InstrumentType;
  currency: Currency;
  assetCategory?: string;
}

export type BondRateType = 'FIXED' | 'CPI' | 'NBP_REF';

export interface BondFamilyResponse {
  family: string;
  termMonths: number;
  rateType: BondRateType;
  payout: 'AT_MATURITY' | 'COUPON';
}
