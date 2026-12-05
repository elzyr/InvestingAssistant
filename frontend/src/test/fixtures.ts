import type { BondFamilyResponse, InstrumentResponse } from '../types/instrument.ts';
import type { TransactionResponse } from '../types/portfolio.ts';

export const BOND_FAMILIES: BondFamilyResponse[] = [
  { family: 'OTS', termMonths: 3, rateType: 'FIXED', payout: 'AT_MATURITY' },
  { family: 'ROR', termMonths: 12, rateType: 'NBP_REF', payout: 'COUPON' },
  { family: 'DOR', termMonths: 24, rateType: 'NBP_REF', payout: 'COUPON' },
  { family: 'TOS', termMonths: 36, rateType: 'FIXED', payout: 'AT_MATURITY' },
  { family: 'COI', termMonths: 48, rateType: 'CPI', payout: 'COUPON' },
  { family: 'ROS', termMonths: 72, rateType: 'CPI', payout: 'AT_MATURITY' },
  { family: 'EDO', termMonths: 120, rateType: 'CPI', payout: 'AT_MATURITY' },
  { family: 'ROD', termMonths: 144, rateType: 'CPI', payout: 'AT_MATURITY' },
];

export const makeInstrument = (over: Partial<InstrumentResponse> = {}): InstrumentResponse => ({
  id: 'inst',
  symbol: 'SYM',
  name: 'Instrument',
  type: 'ETF',
  currency: 'EUR',
  ...over,
});

export const makeTransaction = (over: Partial<TransactionResponse> = {}): TransactionResponse => ({
  id: 'tx',
  instrumentId: 'inst',
  transactionType: 'BUY',
  quantity: 1,
  price: 100,
  commission: 0,
  currency: 'PLN',
  exchangeRate: 1,
  executedAt: '2026-01-01T12:00:00',
  ...over,
});
