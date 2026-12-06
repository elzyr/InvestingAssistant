import { describe, expect, it } from 'vitest';
import {
  createInitialTransactionFormState,
  transactionFormReducer,
} from './transactionFormReducer.ts';
import { BOND_FAMILIES, makeInstrument, makeTransaction } from '../../test/fixtures.ts';

const EQUITY_INST = makeInstrument({ id: 'inst-etf', symbol: 'SXR8.DE', name: 'iShares Core S&P 500' });
const BOND_INST = makeInstrument({ id: 'inst-bond', symbol: 'EDO', name: 'Obligacje EDO', type: 'BOND', currency: 'PLN' });

describe('transactionFormReducer', () => {
  it('initializes with explicit instrument and updates currency and price on select/load', () => {
    const empty = createInitialTransactionFormState({
      transaction: null,
      cachedInstruments: [EQUITY_INST, BOND_INST],
      defaultCurrency: 'PLN',
      todayDate: '2026-04-15',
    });
    expect(empty.selectedInstrument).toBe(null);
    expect(empty.currency).toBe('PLN');

    const selectedBond = transactionFormReducer(
      createInitialTransactionFormState({
        instrument: EQUITY_INST,
        defaultCurrency: 'PLN',
        todayDate: '2026-04-15',
      }),
      { type: 'SELECT_INSTRUMENT', instrument: BOND_INST }
    );
    expect(selectedBond.currency).toBe('PLN');
    expect(selectedBond.price).toBe('100.00');
    expect(selectedBond.loadingPrice).toBe(false);

    const selectedEquity = transactionFormReducer(selectedBond, {
      type: 'SELECT_INSTRUMENT',
      instrument: EQUITY_INST,
    });
    expect(selectedEquity.currency).toBe('EUR');
    expect(selectedEquity.loadingPrice).toBe(true);

    const loaded = transactionFormReducer(selectedEquity, { type: 'PRICE_LOADED', price: 512.345 });
    expect(loaded.price).toBe('5123.45');
    expect(transactionFormReducer(loaded, { type: 'PRICE_LOAD_FINISHED' }).loadingPrice).toBe(false);

    const editedPrice = transactionFormReducer(selectedEquity, {
      type: 'SET_FIELD',
      field: 'price',
      value: '2500',
    });
    expect(transactionFormReducer(editedPrice, { type: 'PRICE_LOADED', price: 512.345 }).price).toBe('2500');
  });

  it('computes total price in edit mode for equities and preserves unit price for bond sells', () => {
    const editedEquity = createInitialTransactionFormState({
      transaction: makeTransaction({
        instrumentId: EQUITY_INST.id,
        transactionType: 'BUY',
        quantity: 4,
        price: 125.5,
      }),
      cachedInstruments: [EQUITY_INST],
      defaultCurrency: 'PLN',
    });
    expect(editedEquity.price).toBe('502');

    const editedBondSell = createInitialTransactionFormState({
      transaction: makeTransaction({
        instrumentId: BOND_INST.id,
        transactionType: 'SELL',
        quantity: 5,
        price: 102.4,
      }),
      cachedInstruments: [BOND_INST],
      defaultCurrency: 'PLN',
    });
    expect(editedBondSell.price).toBe('102.4');
  });

  it('hydrates edit mode transaction, parses bond series metadata, and distinguishes zero bondMargin by family', () => {
    const edited = createInitialTransactionFormState({
      transaction: makeTransaction({
        instrumentId: BOND_INST.id,
        quantity: 25,
        executedAt: '2024-05-01T12:00:00',
        seriesName: 'EDO0534',
        bondRate: 6.8,
        bondMargin: 2.0,
        termMonths: 120,
      }),
      cachedInstruments: [BOND_INST],
      bondFamilies: BOND_FAMILIES,
      defaultCurrency: 'PLN',
    });

    expect(edited.quantity).toBe('25');
    expect(edited.interestType).toBe('INFLATION');
    expect(edited.bondMargin).toBe('2');
    expect(edited.termMonths).toBe('120');
    expect(edited.transactionDate).toBe('2024-05-01');

    const preservedEditSeries = transactionFormReducer(edited, {
      type: 'SET_SERIES_NAME',
      value: 'TOS0127',
      families: BOND_FAMILIES,
      preserveDate: true,
    });
    expect(preservedEditSeries.transactionDate).toBe('2024-05-01');

    const clearedMargin = transactionFormReducer(edited, {
      type: 'SET_FIELD',
      field: 'interestType',
      value: 'FIXED',
    });
    expect(clearedMargin.bondMargin).toBe('');

    const tosZeroMargin = createInitialTransactionFormState({
      transaction: makeTransaction({
        instrumentId: BOND_INST.id,
        seriesName: 'TOS0228',
        bondRate: 5.95,
        bondMargin: 0,
        termMonths: 36,
      }),
      cachedInstruments: [BOND_INST],
      bondFamilies: BOND_FAMILIES,
      defaultCurrency: 'PLN',
    });
    expect(tosZeroMargin.interestType).toBe('FIXED');

    const coiZeroMargin = createInitialTransactionFormState({
      transaction: makeTransaction({
        instrumentId: BOND_INST.id,
        currency: 'CHF',
        seriesName: 'COI0130',
        bondRate: 6.25,
        bondMargin: 0,
        termMonths: 48,
      }),
      cachedInstruments: [BOND_INST],
      bondFamilies: BOND_FAMILIES,
      defaultCurrency: 'CHF',
    });
    expect(coiZeroMargin.interestType).toBe('INFLATION');
    expect(coiZeroMargin.currency).toBe('CHF');

    const customZeroMargin = createInitialTransactionFormState({
      transaction: makeTransaction({
        instrumentId: BOND_INST.id,
        seriesName: 'CUSTOM-IDX',
        bondRate: 5.5,
        bondMargin: 0,
        termMonths: 60,
      }),
      cachedInstruments: [BOND_INST],
      bondFamilies: BOND_FAMILIES,
      defaultCurrency: 'PLN',
    });
    expect(customZeroMargin.interestType).toBe('INFLATION');
  });

  it('resets DIVIDEND to BUY for bonds and preserves SELL date on SET_SERIES_NAME', () => {
    const baseEquity = createInitialTransactionFormState({
      instrument: EQUITY_INST,
      defaultCurrency: 'PLN',
      todayDate: '2026-04-15',
    });
    const dividendState = transactionFormReducer(baseEquity, {
      type: 'SET_FIELD',
      field: 'transactionType',
      value: 'DIVIDEND',
    });
    const switchedToBond = transactionFormReducer(dividendState, {
      type: 'SELECT_INSTRUMENT',
      instrument: BOND_INST,
    });
    expect(switchedToBond.transactionType).toBe('BUY');
    expect(switchedToBond.termMonths).toBe('36');

    const sellBond = transactionFormReducer(switchedToBond, {
      type: 'SET_FIELD',
      field: 'transactionType',
      value: 'SELL',
    });
    const sellWithSeries = transactionFormReducer(sellBond, {
      type: 'SET_SERIES_NAME',
      value: 'EDO0534',
      families: BOND_FAMILIES,
    });
    expect(sellWithSeries.transactionDate).toBe('2026-04-15');
    expect(sellWithSeries.termMonths).toBe('120');

    const buyWithSeries = transactionFormReducer(switchedToBond, {
      type: 'SET_SERIES_NAME',
      value: 'EDO0534',
      families: BOND_FAMILIES,
    });
    expect(buyWithSeries.transactionDate).toBe('2024-05-01');
  });

  it('handles fxFeePct defaults on instrument switch, edit hydration, and currency toggle', () => {
    const usdStock = makeInstrument({ id: 'inst-usd', symbol: 'AAPL', type: 'STOCK', currency: 'USD' });
    const plnEtf = makeInstrument({ id: 'inst-pln', symbol: 'ETFSP500.WA', currency: 'PLN' });

    const crossState = createInitialTransactionFormState({
      instrument: usdStock,
      defaultCurrency: 'PLN',
      todayDate: '2026-04-15',
    });
    expect(crossState.fxFeePct).toBe('0.5');
    expect(transactionFormReducer(crossState, { type: 'SELECT_INSTRUMENT', instrument: plnEtf }).fxFeePct).toBe('0');

    const fromBondBackToUsd = transactionFormReducer(
      transactionFormReducer(crossState, { type: 'SELECT_INSTRUMENT', instrument: BOND_INST }),
      { type: 'SELECT_INSTRUMENT', instrument: usdStock }
    );
    expect(fromBondBackToUsd.fxFeePct).toBe('0.5');

    const editHydrated = createInitialTransactionFormState({
      transaction: makeTransaction({ instrumentId: 'inst-usd', currency: 'USD', fxFeePct: 0.25 }),
      instrument: usdStock,
      cachedInstruments: [usdStock],
      defaultCurrency: 'PLN',
    });
    expect(editHydrated.fxFeePct).toBe('0.25');

    const editMissingFee = createInitialTransactionFormState({
      transaction: makeTransaction({ instrumentId: 'inst-usd', currency: 'USD' }),
      instrument: usdStock,
      cachedInstruments: [usdStock],
      defaultCurrency: 'PLN',
    });
    expect(editMissingFee.fxFeePct).toBe('0');

    const plnStart = createInitialTransactionFormState({
      instrument: plnEtf,
      defaultCurrency: 'PLN',
      todayDate: '2026-04-15',
    });
    const toUsd = transactionFormReducer(plnStart, { type: 'SET_FIELD', field: 'currency', value: 'USD' });
    expect(toUsd.fxFeePct).toBe('0.5');

    const withCustom = transactionFormReducer(toUsd, { type: 'SET_FIELD', field: 'fxFeePct', value: '0.75' });
    const toEur = transactionFormReducer(withCustom, { type: 'SET_FIELD', field: 'currency', value: 'EUR' });
    expect(toEur.fxFeePct).toBe('0.75');

    const backToPln = transactionFormReducer(toEur, { type: 'SET_FIELD', field: 'currency', value: 'PLN' });
    expect(backToPln.fxFeePct).toBe('0');

    const bondCurrencyChanged = transactionFormReducer(
      createInitialTransactionFormState({ instrument: BOND_INST, defaultCurrency: 'PLN' }),
      { type: 'SET_FIELD', field: 'currency', value: 'USD' }
    );
    expect(bondCurrencyChanged.fxFeePct).toBe('0');
  });
});
