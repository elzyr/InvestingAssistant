import { useCallback, useEffect, useMemo, useReducer, useRef } from 'react';
import { useTranslation } from 'react-i18next';
import { isCancel } from 'axios';
import { marketService } from '../../services/market.service.ts';
import { standardizeDate } from '../../utils/domain/dates.ts';
import { isBondInstrument, isBondItem } from '../../utils/domain/assets.ts';
import { skipToken } from '@reduxjs/toolkit/query';
import { getApiErrorMessage } from '../../api/baseApi.ts';
import {
  instrumentIdsOf,
  useCreateTransactionMutation,
  useDeleteTransactionMutation,
  useGetInstrumentsByIdsQuery,
  useGetTransactionsQuery,
  useUpdateTransactionMutation,
} from '../../api/portfolioApi.ts';
import type { Currency } from '../../types/auth.ts';
import type { InstrumentResponse } from '../../types/instrument.ts';
import type { TransactionResponse } from '../../types/portfolio.ts';
import {
  createInitialTransactionFormState,
  getTodayLocalDateStr,
  transactionFormReducer,
  type TransactionFormField,
  type TransactionFormState,
} from './transactionFormReducer.ts';

const EMPTY_TRANSACTIONS: TransactionResponse[] = [];

interface UseTransactionFormParams {
  onClose: () => void;
  portfolioId: string;
  defaultCurrency: Currency;
  transaction?: TransactionResponse | null;
  instrument?: InstrumentResponse;
}

export function useTransactionForm({
  onClose,
  portfolioId,
  defaultCurrency,
  transaction,
  instrument,
}: UseTransactionFormParams) {
  const { t } = useTranslation();
  const [createTransaction] = useCreateTransactionMutation();
  const [updateTransaction] = useUpdateTransactionMutation();
  const [deleteTransaction] = useDeleteTransactionMutation();
  const reduxTransactions = useGetTransactionsQuery(portfolioId).data ?? EMPTY_TRANSACTIONS;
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
    () =>
      (reduxInstruments ?? []).filter(
        (i) => i.type === 'ETF' || i.type === 'BOND' || i.type === 'STOCK'
      ),
    [reduxInstruments]
  );

  const [state, dispatch] = useReducer(transactionFormReducer, undefined, () =>
    createInitialTransactionFormState({
      transaction,
      instrument,
      cachedInstruments,
      defaultCurrency,
    })
  );

  const setField = useCallback(
    <K extends TransactionFormField>(field: K, value: TransactionFormState[K]) => {
      dispatch({ type: 'SET_FIELD', field, value });
    },
    []
  );

  const priceAbortRef = useRef<AbortController | null>(null);

  const loadLivePrice = useCallback((symbol: string) => {
    priceAbortRef.current?.abort();
    const controller = new AbortController();
    priceAbortRef.current = controller;
    marketService
      .getPrice(symbol, controller.signal)
      .then((quote) => {
        if (!controller.signal.aborted && quote?.price) {
          dispatch({ type: 'PRICE_LOADED', price: quote.price });
        }
      })
      .catch((err: unknown) => {
        if (!isCancel(err)) {
          console.warn(`Failed to fetch price for ${symbol}:`, err);
        }
      })
      .finally(() => {
        if (priceAbortRef.current === controller) {
          priceAbortRef.current = null;
          dispatch({ type: 'PRICE_LOAD_FINISHED' });
        }
      });
  }, []);

  useEffect(() => {
    if (!transaction && instrument && !isBondInstrument(instrument)) {
      loadLivePrice(instrument.symbol);
    }
    return () => {
      priceAbortRef.current?.abort();
    };
  }, [transaction, instrument, loadLivePrice]);

  const handleInstrumentSelect = useCallback(
    (inst: InstrumentResponse) => {
      priceAbortRef.current?.abort();
      priceAbortRef.current = null;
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
      dispatch({ type: 'SET_SERIES_NAME', value: val, preserveDate: isEdit });
    },
    [isEdit]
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
      setField('error', t('transactionModal.errorSelectInstrument'));
      return;
    }
    const q = parseFloat(state.quantity);
    const p = isBond && state.transactionType === 'BUY' ? 100.0 : parseFloat(state.price);
    const c = parseFloat(state.commission) || 0;
    const rawFee = state.fxFeePct.trim();
    const parsedFee = rawFee === '' ? undefined : parseFloat(rawFee);

    if (isNaN(q) || q <= 0) {
      setField('error', t('transactionModal.errorQuantityPositive'));
      return;
    }
    if (isNaN(p) || p <= 0) {
      setField('error', t('transactionModal.errorPricePositive'));
      return;
    }
    if (!isBond && parsedFee !== undefined && (isNaN(parsedFee) || parsedFee < 0 || parsedFee > 100)) {
      setField('error', t('transactionModal.errorCreateFailed'));
      return;
    }
    if (isBond && state.transactionType === 'BUY') {
      const parsedRate = parseFloat(state.bondRate);
      if (isNaN(parsedRate) || parsedRate < 0) {
        setField('error', t('transactionModal.errorBondRatePositive'));
        return;
      }
      if (state.interestType === 'INFLATION') {
        const parsedMargin = parseFloat(state.bondMargin);
        if (isNaN(parsedMargin) || parsedMargin < 0) {
          setField('error', t('transactionModal.errorBondMarginPositive'));
          return;
        }
      }
    }

    setField('submitting', true);
    setField('error', null);

    const todayStr = getTodayLocalDateStr();
    const selectedDate = state.transactionDate ? standardizeDate(state.transactionDate) : '';
    const executedAt = selectedDate
      ? isEdit &&
        transaction?.executedAt &&
        transaction.executedAt.includes('T') &&
        standardizeDate(transaction.executedAt) === selectedDate
        ? transaction.executedAt
        : selectedDate === todayStr
        ? (() => {
            const now = new Date();
            const hh = String(now.getHours()).padStart(2, '0');
            const mm = String(now.getMinutes()).padStart(2, '0');
            const ss = String(now.getSeconds()).padStart(2, '0');
            return `${selectedDate}T${hh}:${mm}:${ss}`;
          })()
        : `${selectedDate}T12:00:00`
      : undefined;
    const isBondBuy = isBond && state.transactionType === 'BUY';
    const requestPayload = {
      instrumentId: effectiveInstrumentId,
      transactionType: state.transactionType,
      quantity: q,
      price: p,
      commission: c,
      currency: isBond ? 'PLN' : state.currency,
      executedAt,
      fxFeePct: !isBond ? parsedFee : undefined,
      seriesName: isBond && state.seriesName.trim() ? state.seriesName.trim() : undefined,
      bondRate: isBondBuy && state.bondRate ? parseFloat(state.bondRate) : undefined,
      bondMargin:
        isBondBuy && state.interestType === 'INFLATION' && state.bondMargin
          ? parseFloat(state.bondMargin)
          : undefined,
      termMonths: isBondBuy ? parseInt(state.termMonths || '36', 10) : undefined,
    };

    try {
      if (isEdit && transaction) {
        await updateTransaction({
          portfolioId,
          transactionId: transaction.id,
          request: requestPayload,
        }).unwrap();
      } else {
        await createTransaction({ portfolioId, request: requestPayload }).unwrap();
      }
      onClose();
    } catch (err: unknown) {
      setField(
        'error',
        getApiErrorMessage(
          err,
          isEdit ? t('transactionModal.errorUpdateFailed') : t('transactionModal.errorCreateFailed')
        )
      );
    } finally {
      setField('submitting', false);
    }
  };

  const handleDelete = async () => {
    if (!transaction) {
      return;
    }
    setField('deleting', true);
    setField('error', null);
    try {
      await deleteTransaction({ portfolioId, transactionId: transaction.id }).unwrap();
      onClose();
    } catch (err: unknown) {
      setField('error', getApiErrorMessage(err, t('transactionModal.errorDeleteFailed')));
    } finally {
      setField('deleting', false);
    }
  };

  return {
    state,
    setField,
    isEdit,
    isBond,
    effectiveInstrumentId,
    selectedInstrument,
    cachedInstruments,
    ownedInstrumentIds,
    ownedSymbols,
    handleInstrumentSelect,
    handleSeriesNameChange,
    handleSubmit,
    handleDelete,
  };
}
