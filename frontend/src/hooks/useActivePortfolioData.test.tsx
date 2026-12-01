import { act, renderHook, waitFor } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { makeStore, storeWrapper } from '../test/renderWithProviders.tsx'
import { mockApi } from '../test/mockApi.ts'
import { setActivePortfolioId } from '../store/slices/portfolio.slice.ts'
import type { AuthState } from '../types/auth.ts'
import type { PortfolioResponse } from '../types/portfolio.ts'
import { useActivePortfolioData } from './useActivePortfolioData.ts'

const portfolio = (id: string): PortfolioResponse =>
  ({ id, name: id, baseCurrency: 'EUR', userId: 'u1', createdAt: '2026-01-01T00:00:00Z' }) as PortfolioResponse

const auth: AuthState = {
  user: { id: 'u1', email: 'a@b.pl', firstName: 'A', lastName: 'B', role: 'USER', baseCurrency: 'EUR', createdAt: '' },
  isAuthenticated: true,
  isInitialized: true,
  loading: false,
  error: null,
}

describe('useActivePortfolioData', () => {
  it('creates a localized default portfolio once when the list is empty', async () => {
    const created = portfolio('p-new')
    let list: PortfolioResponse[] = []
    const calls = mockApi({
      'GET /api/portfolios': () => list,
      'POST /api/portfolios': () => {
        list = [created]
        return created
      },
      'GET /api/portfolios/p-new/valuation': () => ({ positions: [] }),
      'GET /api/portfolios/p-new/timeline': () => ({}),
      'GET /api/portfolios/p-new/transactions': () => [],
    })
    const { result } = renderHook(() => useActivePortfolioData(), {
      wrapper: storeWrapper(makeStore({ auth })),
    })

    await waitFor(() => expect(result.current.activePortfolioId).toBe('p-new'))

    const posts = calls.filter((c) => c.method?.toUpperCase() === 'POST')
    expect(posts).toHaveLength(1)
    expect(posts[0].data).toEqual({ name: 'Main', baseCurrency: 'EUR' })
  })

  it('loads data for the selected portfolio and respects skip flags', async () => {
    const calls = mockApi({
      'GET /api/portfolios': () => [portfolio('p1'), portfolio('p2')],
      'GET /api/portfolios/p2/reports/2026': () => ({ availableYears: [2026] }),
    })
    const store = makeStore({ auth })
    store.dispatch(setActivePortfolioId('p2'))
    const { result } = renderHook(
      () =>
        useActivePortfolioData({
          reportYear: 2026,
          skipValuation: true,
          skipTimeline: true,
          skipTransactions: true,
        }),
      { wrapper: storeWrapper(store) },
    )

    await waitFor(() => expect(result.current.report).not.toBeNull())

    expect(result.current.activePortfolioId).toBe('p2')
    expect(calls.map((c) => c.url)).toEqual(['/api/portfolios', '/api/portfolios/p2/reports/2026'])
  })

  it('surfaces the first query error and lets the user dismiss it', async () => {
    mockApi({
      'GET /api/portfolios': () => [portfolio('p1')],
      'GET /api/portfolios/p1/valuation': () => new Error('boom'),
      'GET /api/portfolios/p1/timeline': () => ({}),
      'GET /api/portfolios/p1/transactions': () => [],
    })
    const { result } = renderHook(() => useActivePortfolioData(), {
      wrapper: storeWrapper(makeStore({ auth })),
    })

    await waitFor(() => expect(result.current.error).toBe('errors.fetchPositions'))

    act(() => result.current.dismissError())
    expect(result.current.error).toBeNull()
  })

  it('shows the same error again when it recurs after a dismissed failure', async () => {
    mockApi({
      'GET /api/portfolios': () => [portfolio('p1')],
      'GET /api/portfolios/p1/valuation': () => new Error('boom'),
      'GET /api/portfolios/p1/timeline': () => ({}),
      'GET /api/portfolios/p1/transactions': () => [],
    })
    const { result } = renderHook(() => useActivePortfolioData(), {
      wrapper: storeWrapper(makeStore({ auth })),
    })
    await waitFor(() => expect(result.current.error).toBe('errors.fetchPositions'))
    act(() => result.current.dismissError())

    act(() => result.current.refreshData())

    await waitFor(() => expect(result.current.error).toBe('errors.fetchPositions'))
  })

  it('reports a failed default portfolio creation without retrying', async () => {
    const calls = mockApi({
      'GET /api/portfolios': () => [],
      'POST /api/portfolios': () => new Error('boom'),
    })
    const { result } = renderHook(() => useActivePortfolioData(), {
      wrapper: storeWrapper(makeStore({ auth })),
    })

    await waitFor(() => expect(result.current.error).toBe('errors.createPortfolio'))

    expect(calls.filter((c) => c.method?.toUpperCase() === 'POST')).toHaveLength(1)
  })

  it('refreshData retries a failed instruments request', async () => {
    let instrumentCalls = 0
    mockApi({
      'GET /api/portfolios': () => [portfolio('p1')],
      'GET /api/portfolios/p1/valuation': () => ({ positions: [] }),
      'GET /api/portfolios/p1/timeline': () => ({}),
      'GET /api/portfolios/p1/transactions': () => [{ id: 't1', instrumentId: 'i1' }],
      'GET /api/instruments': () => (++instrumentCalls === 1 ? new Error('boom') : [{ id: 'i1', symbol: 'AAA' }]),
    })
    const { result } = renderHook(() => useActivePortfolioData(), {
      wrapper: storeWrapper(makeStore({ auth })),
    })
    await waitFor(() => expect(result.current.error).toBe('errors.generalError'))

    act(() => result.current.refreshData())

    await waitFor(() => expect(result.current.instruments).toHaveProperty('i1'))
    expect(result.current.error).toBeNull()
  })
})
