import { useCallback, useEffect, useMemo, useReducer, useRef } from 'react';
import { useTranslation } from 'react-i18next';
import { useLazyGetPriceQuery } from '../../api/marketApi.ts';
import { standardizeDate } from '../../utils/domain/dates.ts';
import { isBondInstrument, isBondItem, isTradeableInstrument } from '../../utils/domain/assets.ts';
import { skipToken } from '@reduxjs/toolkit/query';
import { getApiErrorMessage } from '../../api/baseApi.ts';
import {
  instrumentIdsOf,
  useCreateTransactionMutation,
  useDeleteTransactionMutation,
  useGetBondFamiliesQuery,
  useGetInstrumentsByIdsQuery,
  useGetTransactionsQuery,
  useUpdateTransactionMutation,
} from '../../api/portfolioApi.ts';
import type { Currency } from '../../types/auth.ts';
import type { BondFamilyResponse, InstrumentResponse } from '../../types/instrument.ts';
import type { TransactionResponse } from '../../types/portfolio.ts';
import {
  createInitialTransactionFormState,
  getTodayLocalDateStr,
  transactionFormReducer,
  type TransactionFormField,
  type TransactionFormState,
} from './transactionFormReducer.ts';

const EMPTY_TRANSACTIONS: TransactionResponse[] = [];
const EMPTY_FAMILIES: BondFamilyResponse[] = [];

function buildExecutedAt(
  transactionDate: string,
  transaction?: TransactionResponse | null
): string | undefined {
  if (!transactionDate) return undefined;
  const selectedDate = standardizeDate(transactionDate);
  if (
    transaction?.executedAt?.includes('T') &&
    standardizeDate(transaction.executedAt) === selectedDate
  ) {
    return transaction.executedAt;
  }
  if (selectedDate === getTodayLocalDateStr()) {
    const now = new Date();
    const hh = String(now.getHours()).padStart(2, '0');
    const mm = String(now.getMinutes()).padStart(2, '0');
    const ss = String(now.getSeconds()).padStart(2, '0');
    return `${selectedDate}T${hh}:${mm}:${ss}`;
  }
  return `${selectedDate}T12:00:00`;
}

interface UseTransactionFormParams {
  onClose: () => void;
  onSuccess?: (action: 'create' | 'update' | 'delete') => void;
  portfolioId: string;
  defaultCurrency: Currency;
  transaction?: TransactionResponse | null;
  instrument?: InstrumentResponse;
}

export function useTransactionForm({
  onClose,
  onSuccess,
  portfolioId,
  defaultCurrency,
  transaction,
  instrument,
}: UseTransactionFormParams) {
  const { t } = useTranslation();
  const [createTransaction, { isLoading: creating }] = useCreateTransactionMutation();
  const [updateTransaction, { isLoading: updating }] = useUpdateTransactionMutation();
  const [deleteTransaction, { isLoading: isDeleting }] = useDeleteTransactionMutation();
  const reduxTransactions = useGetTransactionsQuery(portfolioId).data ?? EMPTY_TRANSACTIONS;
  const bondFamilies = useGetBondFamiliesQuery().data ?? EMPTY_FAMILIES;
  const instrumentIds = useMemo(() => instrumentIdsOf(reduxTransactions), [reduxTransactions]);
  const reduxInstruments = useGetInstrumentsByIdsQuery(
    instrumentIds.length > 0 ? instrumentIds : skipToken
  ).data;

  const { ownedInstrumentIds, ownedSymbols } = useMemo(() => {
    const ids = new Set<string>();
    const symbols = new Set<string>();
    for (const tx of reduxTransactions) {
      if (tx.instrumentId) ids.add(tx.instrumentId);
      if (tx.seriesName) symbols.add(tx.seriesName);
    }
    return { ownedInstrumentIds: ids, ownedSymbols: symbols };
  }, [reduxTransactions]);

  const cachedInstruments = useMemo(
    () => (reduxInstruments ?? []).filter(isTradeableInstrument),
    [reduxInstruments]
  );

  const [state, dispatch] = useReducer(transactionFormReducer, undefined, () =>
    createInitialTransactionFormState({
      transaction,
      instrument,
      cachedInstruments,
      bondFamilies,
      defaultCurrency,
    })
  );

  const setField = useCallback(
    <K extends TransactionFormField>(field: K, value: TransactionFormState[K]) => {
      dispatch({ type: 'SET_FIELD', field, value });
    },
    []
  );

  const setError = useCallback(
    (msg: string | null) => setField('error', msg),
    [setField]
  );

  const [fetchPrice] = useLazyGetPriceQuery();
  const priceRequestRef = useRef<{ abort: () => void } | null>(null);

  const loadLivePrice = useCallback(
    (symbol: string) => {
      priceRequestRef.current?.abort();
      const request = fetchPrice(symbol);
      priceRequestRef.current = request;
      request
        .unwrap()
        .then((quote) => {
          if (priceRequestRef.current === request && quote?.price) {
            dispatch({ type: 'PRICE_LOADED', price: quote.price });
          }
        })
        .catch((err: unknown) => {
          if ((err as { name?: string })?.name !== 'AbortError') {
            console.warn(`Failed to fetch price for ${symbol}:`, err);
          }
        })
        .finally(() => {
          if (priceRequestRef.current === request) {
            priceRequestRef.current = null;
            dispatch({ type: 'PRICE_LOAD_FINISHED' });
          }
        });
    },
    [fetchPrice]
  );

  useEffect(() => {
    if (!transaction && instrument && !isBondInstrument(instrument)) {
      loadLivePrice(instrument.symbol);
    }
    return () => {
      priceRequestRef.current?.abort();
    };
  }, [transaction, instrument, loadLivePrice]);

  const handleInstrumentSelect = useCallback(
    (inst: InstrumentResponse) => {
      priceRequestRef.current?.abort();
      priceRequestRef.current = null;
      dispatch({ type: 'SELECT_INSTRUMENT', instrument: inst });
      if (!isBondInstrument(inst)) {
        loadLivePrice(inst.symbol);
      }
    },
    [loadLivePrice]
  );

  const isEdit = Boolean(transaction);
  const handleSeriesNameChange = useCallback(
    (val: string) => {
      dispatch({ type: 'SET_SERIES_NAME', value: val, families: bondFamilies, preserveDate: isEdit });
    },
    [isEdit, bondFamilies]
  );

  const effectiveInstrumentId =
    state.selectedInstrument?.id || transaction?.instrumentId || instrument?.id || '';
  const selectedInstrument =
    state.selectedInstrument ||
    cachedInstruments.find((i) => i.id === effectiveInstrumentId) ||
    instrument;
  const isBond = isBondItem(transaction ?? {}, selectedInstrument);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!effectiveInstrumentId) {
      setError(t('transactionModal.errorSelectInstrument'));
      return;
    }
    const q = parseFloat(state.quantity);
    const isBondBuy = isBond && state.transactionType === 'BUY';
    const rawPriceInput = isBondBuy ? 100.0 : parseFloat(state.price);
    const c = parseFloat(state.commission) || 0;
    const rawFee = state.fxFeePct.trim();
    const parsedFee = rawFee === '' ? undefined : parseFloat(rawFee);

    if (isNaN(q) || q <= 0) {
      setError(t('transactionModal.errorQuantityPositive'));
      return;
    }
    if (isNaN(rawPriceInput) || rawPriceInput <= 0) {
      setError(t('transactionModal.errorPricePositive'));
      return;
    }
    const p = isBond ? rawPriceInput : Number((rawPriceInput / q).toFixed(6));
    if (!Number.isFinite(p) || p <= 0) {
      setError(t('transactionModal.errorPricePositive'));
      return;
    }
    if (!isBond && parsedFee !== undefined && (isNaN(parsedFee) || parsedFee < 0 || parsedFee > 100)) {
      setError(t('transactionModal.errorFxFeeRange'));
      return;
    }

    if (isBond && !state.seriesName.trim()) {
      setError(t('transactionModal.errorSeriesRequired'));
      return;
    }

    let parsedRate: number | undefined;
    let parsedMargin: number | undefined;
    if (isBondBuy) {
      parsedRate = parseFloat(state.bondRate);
      if (isNaN(parsedRate) || parsedRate < 0) {
        setError(t('transactionModal.errorBondRatePositive'));
        return;
      }
      if (state.interestType === 'INFLATION') {
        parsedMargin = parseFloat(state.bondMargin);
        if (isNaN(parsedMargin) || parsedMargin < 0) {
          setError(t('transactionModal.errorBondMarginPositive'));
          return;
        }
      }
    }

    setError(null);

    const requestPayload = {
      instrumentId: effectiveInstrumentId,
      transactionType: state.transactionType,
      quantity: q,
      price: p,
      commission: c,
      currency: isBond ? 'PLN' : state.currency,
      executedAt: buildExecutedAt(state.transactionDate, transaction),
      fxFeePct: !isBond ? parsedFee : undefined,
      seriesName: isBond && state.seriesName.trim() ? state.seriesName.trim() : undefined,
      bondRate: parsedRate,
      bondMargin: parsedMargin,
      termMonths: isBondBuy ? parseInt(state.termMonths || '36', 10) : undefined,
    };

    try {
      if (transaction) {
        await updateTransaction({
          portfolioId,
          transactionId: transaction.id,
          request: requestPayload,
        }).unwrap();
        onSuccess?.('update');
      } else {
        await createTransaction({ portfolioId, request: requestPayload }).unwrap();
        onSuccess?.('create');
      }
      onClose();
    } catch (err: unknown) {
      setError(
        getApiErrorMessage(
          err,
          isEdit ? t('errors.updateTransaction') : t('errors.saveTransaction')
        )
      );
    }
  };

  const handleDelete = async () => {
    if (!transaction) return;
    setError(null);
    try {
      await deleteTransaction({ portfolioId, transactionId: transaction.id }).unwrap();
      onSuccess?.('delete');
      onClose();
    } catch (err: unknown) {
      setError(getApiErrorMessage(err, t('errors.deleteTransaction')));
    }
  };

  return {
    state,
    setField,
    setError,
    isEdit,
    isBond,
    isSubmitting: creating || updating,
    isDeleting,
    effectiveInstrumentId,
    selectedInstrument,
    cachedInstruments,
    bondFamilies,
    ownedInstrumentIds,
    ownedSymbols,
    handleInstrumentSelect,
    handleSeriesNameChange,
    handleSubmit,
    handleDelete,
  };
}
