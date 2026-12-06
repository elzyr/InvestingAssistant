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
  priceEdited: boolean;
  isDirty: boolean;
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
  priceEdited: false,
  isDirty: false,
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
    const resolved =
      cachedInstruments.find((i) => i.id === transaction.instrumentId) || instrument || null;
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
    price: isBond ? '100.00' : '1000.00',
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
  const initialPrice =
    !bond && transaction.quantity != null && transaction.price != null
      ? String(Number((transaction.quantity * transaction.price).toFixed(6)))
      : transaction.price?.toString() || '100';
  return {
    selectedInstrument: resolvedInstrument,
    transactionType: transaction.transactionType,
    quantity: transaction.quantity?.toString() || '1',
    price: initialPrice,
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
    priceEdited: true,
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
        priceEdited: false,
        isDirty: true,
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
        isDirty: true,
        interestType: parsed ? interestTypeOf(parsed.rateType) : state.interestType,
        termMonths: parsed ? parsed.tenure.toString() : state.termMonths,
        transactionDate:
          parsed && shouldAutoFillDate ? parsed.issueDate : state.transactionDate,
      };
    }
    case 'PRICE_LOADED': {
      if (state.priceEdited) return state;
      const qty = parseFloat(state.quantity);
      const total = Number.isFinite(qty) && qty > 0 ? action.price * qty : action.price;
      return { ...state, price: total.toFixed(2) };
    }
    case 'PRICE_LOAD_FINISHED':
      return { ...state, loadingPrice: false };
    case 'SET_FIELD': {
      const dirty = action.field !== 'loadingPrice' && action.field !== 'error';
      if (action.field === 'price') {
        return { ...state, price: action.value as string, priceEdited: true, isDirty: true };
      }
      if (action.field === 'interestType' && action.value === 'FIXED') {
        return { ...state, interestType: 'FIXED', bondMargin: '', isDirty: true };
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
        return { ...state, currency: nextCurrency, fxFeePct: nextFxFee, isDirty: true };
      }
      return { ...state, [action.field]: action.value, ...(dirty ? { isDirty: true } : {}) };
    }
  }
}
