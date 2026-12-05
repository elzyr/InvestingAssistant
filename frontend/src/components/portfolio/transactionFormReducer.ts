import { standardizeDate } from '../../utils/domain/dates.ts';
import {
  findKnownBondFamily,
  isBondInstrument,
  parseBondSeriesMetadata,
} from '../../utils/domain/assets.ts';
import type { Currency } from '../../types/auth.ts';
import type { BondFamilyResponse, BondRateType, InstrumentResponse } from '../../types/instrument.ts';
import type { TransactionResponse, TransactionType } from '../../types/portfolio.ts';

export function getTodayLocalDateStr(): string {
  return standardizeDate(new Date());
}

export interface TransactionFormState {
  selectedInstrument: InstrumentResponse | null;
  transactionType: TransactionType;
  quantity: string;
  price: string;
  commission: string;
  fxFeePct: string;
  currency: Currency;
  defaultCurrency: Currency;
  transactionDate: string;
  seriesName: string;
  interestType: 'FIXED' | 'INFLATION';
  bondRate: string;
  bondMargin: string;
  termMonths: string;
  loadingPrice: boolean;
  error: string | null;
}

export type TransactionFormField =
  | 'transactionType'
  | 'quantity'
  | 'price'
  | 'commission'
  | 'fxFeePct'
  | 'currency'
  | 'transactionDate'
  | 'interestType'
  | 'bondRate'
  | 'bondMargin'
  | 'termMonths'
  | 'loadingPrice'
  | 'error';

function interestTypeOf(rateType: BondRateType): TransactionFormState['interestType'] {
  return rateType === 'CPI' ? 'INFLATION' : 'FIXED';
}

function computeDefaultFxFeePct(
  currency: Currency,
  defaultCurrency: Currency,
  isBond: boolean
): string {
  return !isBond && currency !== defaultCurrency ? '0.5' : '0';
}

const BASE_FORM_FLAGS = {
  loadingPrice: false,
  error: null as string | null,
};

type TransactionFormAction =
  | { type: 'SELECT_INSTRUMENT'; instrument: InstrumentResponse }
  | {
      type: 'SET_SERIES_NAME';
      value: string;
      families: readonly BondFamilyResponse[];
      preserveDate?: boolean;
    }
  | { type: 'PRICE_LOADED'; price: number }
  | { type: 'PRICE_LOAD_FINISHED' }
  | { type: 'SET_FIELD'; field: TransactionFormField; value: TransactionFormState[TransactionFormField] };

export function createInitialTransactionFormState(params: {
  transaction?: TransactionResponse | null;
  instrument?: InstrumentResponse;
  cachedInstruments?: InstrumentResponse[];
  bondFamilies?: readonly BondFamilyResponse[];
  defaultCurrency: Currency;
  todayDate?: string;
}): TransactionFormState {
  const { transaction, instrument, cachedInstruments = [], bondFamilies = [], defaultCurrency, todayDate } = params;
  if (transaction) {
    const resolved = cachedInstruments.find((i) => i.id === transaction.instrumentId) || null;
    return buildEditState(
      transaction,
      resolved,
      bondFamilies,
      todayDate ?? getTodayLocalDateStr(),
      defaultCurrency
    );
  }
  return buildNewState(instrument, defaultCurrency, todayDate ?? getTodayLocalDateStr());
}

function buildNewState(
  instrument: InstrumentResponse | undefined,
  defaultCurrency: Currency,
  todayDate: string
): TransactionFormState {
  const isBond = isBondInstrument(instrument);
  const currency: Currency = isBond
    ? 'PLN'
    : ((instrument?.currency as Currency) || defaultCurrency);
  return {
    selectedInstrument: instrument || null,
    transactionType: 'BUY',
    quantity: '10',
    price: '100.00',
    commission: '0',
    fxFeePct: computeDefaultFxFeePct(currency, defaultCurrency, isBond),
    currency,
    defaultCurrency,
    transactionDate: todayDate,
    seriesName: '',
    interestType: 'FIXED',
    bondRate: '',
    bondMargin: '',
    termMonths: isBond ? '36' : '',
    ...BASE_FORM_FLAGS,
  };
}

function buildEditState(
  transaction: TransactionResponse,
  resolvedInstrument: InstrumentResponse | null,
  families: readonly BondFamilyResponse[],
  fallbackDate: string,
  defaultCurrency: Currency
): TransactionFormState {
  const parsedSeries = transaction.seriesName
    ? parseBondSeriesMetadata(transaction.seriesName, families)
    : null;
  const matchedFamily = findKnownBondFamily(transaction.seriesName || resolvedInstrument?.symbol);
  const rateTypes = [
    parsedSeries?.rateType,
    families.find((f) => f.family === matchedFamily)?.rateType,
    families.find((f) => f.termMonths === transaction.termMonths)?.rateType,
  ];
  const isExplicitFixed = rateTypes.some((r) => r && r !== 'CPI');
  const isInflationBond =
    rateTypes.includes('CPI') ||
    (transaction.bondMargin != null && (transaction.bondMargin > 0 || !isExplicitFixed));
  const bond = isBondInstrument(resolvedInstrument) || transaction.bondRate != null;
  return {
    selectedInstrument: resolvedInstrument,
    transactionType: transaction.transactionType,
    quantity: transaction.quantity?.toString() || '1',
    price: transaction.price?.toString() || '100',
    commission: transaction.commission?.toString() || '0',
    fxFeePct: transaction.fxFeePct?.toString() ?? '0',
    currency: transaction.currency || defaultCurrency,
    defaultCurrency,
    transactionDate: transaction.executedAt ? standardizeDate(transaction.executedAt) : fallbackDate,
    seriesName: transaction.seriesName || '',
    interestType: isInflationBond ? 'INFLATION' : 'FIXED',
    bondRate: transaction.bondRate?.toString() ?? '',
    bondMargin: transaction.bondMargin?.toString() ?? '',
    termMonths: transaction.termMonths ? transaction.termMonths.toString() : bond ? '36' : '',
    ...BASE_FORM_FLAGS,
  };
}

export function transactionFormReducer(
  state: TransactionFormState,
  action: TransactionFormAction
): TransactionFormState {
  switch (action.type) {
    case 'SELECT_INSTRUMENT': {
      const bond = isBondInstrument(action.instrument);
      const nextCurrency: Currency = bond ? 'PLN' : action.instrument.currency || 'USD';
      return {
        ...state,
        selectedInstrument: action.instrument,
        transactionType:
          bond && state.transactionType === 'DIVIDEND' ? 'BUY' : state.transactionType,
        currency: nextCurrency,
        fxFeePct: computeDefaultFxFeePct(nextCurrency, state.defaultCurrency, bond),
        price: bond ? '100.00' : state.price,
        termMonths: bond ? state.termMonths || '36' : '',
        loadingPrice: !bond,
      };
    }
    case 'SET_SERIES_NAME': {
      const parsed = parseBondSeriesMetadata(action.value, action.families);
      const shouldAutoFillDate = state.transactionType === 'BUY' && !action.preserveDate;
      return {
        ...state,
        seriesName: action.value,
        interestType: parsed ? interestTypeOf(parsed.rateType) : state.interestType,
        termMonths: parsed ? parsed.tenure.toString() : state.termMonths,
        transactionDate:
          parsed && shouldAutoFillDate ? parsed.issueDate : state.transactionDate,
      };
    }
    case 'PRICE_LOADED':
      return { ...state, price: action.price.toFixed(2) };
    case 'PRICE_LOAD_FINISHED':
      return { ...state, loadingPrice: false };
    case 'SET_FIELD':
      if (action.field === 'interestType' && action.value === 'FIXED') {
        return { ...state, interestType: 'FIXED', bondMargin: '' };
      }
      if (action.field === 'currency') {
        const nextCurrency = action.value as Currency;
        const bond = isBondInstrument(state.selectedInstrument);
        const nextFxFee =
          bond || nextCurrency === state.defaultCurrency
            ? '0'
            : state.fxFeePct === '0'
            ? '0.5'
            : state.fxFeePct;
        return { ...state, currency: nextCurrency, fxFeePct: nextFxFee };
      }
      return { ...state, [action.field]: action.value };
  }
}
