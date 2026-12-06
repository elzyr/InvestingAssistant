import { act, renderHook } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { makeStore, storeWrapper } from '../../test/renderWithProviders.tsx'
import { mockApi } from '../../test/mockApi.ts'
import type { InstrumentResponse } from '../../types/instrument.ts'
import type { TransactionResponse } from '../../types/portfolio.ts'
import { useTransactionForm } from './useTransactionForm.ts'

const ETF = {
  id: 'inst-etf',
  symbol: 'SXR8.DE',
  name: 'iShares Core S&P 500',
  type: 'ETF',
  currency: 'EUR',
} as InstrumentResponse

const editTx = (id: string, executedAt: string): TransactionResponse =>
  ({
    id,
    instrumentId: ETF.id,
    transactionType: 'BUY',
    quantity: 2,
    price: 100,
    commission: 0,
    currency: 'EUR',
    exchangeRate: 1,
    executedAt,
  }) as TransactionResponse

describe('useTransactionForm executedAt formatting', () => {
  let writes: { method?: string; url?: string; data?: { executedAt?: string; price?: number; quantity?: number } }[]

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date(2026, 3, 15, 8, 5, 9))
    writes = []
    const record = (config: { method?: string; url?: string; data?: unknown }) => {
      writes.push(config as (typeof writes)[number])
      return { id: 'tx' }
    }
    mockApi({
      'GET /api/portfolios/p-1/transactions': () => [],
      'GET /api/market/prices/SXR8.DE': () => ({ symbol: 'SXR8.DE', price: 150, currency: 'EUR', source: 'test' }),
      'POST /api/portfolios/p-1/transactions': record,
      'PUT /api/portfolios/p-1/transactions/tx-edit-1': record,
      'PUT /api/portfolios/p-1/transactions/tx-edit-2': record,
    })
  })

  afterEach(() => {
    vi.useRealTimers()
  })

  async function submit(params: { transaction?: TransactionResponse }) {
    const { result } = renderHook(
      () =>
        useTransactionForm({
          onClose: () => {},
          portfolioId: 'p-1',
          defaultCurrency: 'PLN',
          instrument: ETF,
          ...params,
        }),
      { wrapper: storeWrapper(makeStore()) },
    )
    await act(async () => {
      await result.current.handleSubmit({ preventDefault() {} } as never)
    })
  }

  it('uses local HH:mm:ss for today on create', async () => {
    await submit({})

    expect(writes.at(-1)?.data?.executedAt).toBe('2026-04-15T08:05:09')
  })

  it('preserves the stored timestamp when the date is unchanged on edit', async () => {
    await submit({ transaction: editTx('tx-edit-1', '2026-04-10T09:15:30') })

    expect(writes.at(-1)?.url).toBe('/api/portfolios/p-1/transactions/tx-edit-1')
    expect(writes.at(-1)?.data?.executedAt).toBe('2026-04-10T09:15:30')
  })

  it('uses noon for a past date without a time part', async () => {
    await submit({ transaction: editTx('tx-edit-2', '2026-04-10') })

    expect(writes.at(-1)?.data?.executedAt).toBe('2026-04-10T12:00:00')
    expect(writes.at(-1)?.data?.price).toBe(100)
  })

  it('divides total price by quantity and rounds to 6 decimals on submit', async () => {
    const { result } = renderHook(
      () =>
        useTransactionForm({
          onClose: () => {},
          portfolioId: 'p-1',
          defaultCurrency: 'PLN',
          instrument: ETF,
        }),
      { wrapper: storeWrapper(makeStore()) },
    )

    act(() => {
      result.current.setField('quantity', '3')
      result.current.setField('price', '1000')
    })

    await act(async () => {
      await result.current.handleSubmit({ preventDefault() {} } as never)
    })

    expect(writes.at(-1)?.data?.quantity).toBe(3)
    expect(writes.at(-1)?.data?.price).toBe(333.333333)
  })
})
