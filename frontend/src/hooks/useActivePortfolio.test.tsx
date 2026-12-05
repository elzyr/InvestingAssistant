import { act, renderHook, waitFor } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { makeStore, storeWrapper } from '../test/renderWithProviders.tsx';
import { mockApi } from '../test/mockApi.ts';
import { setActivePortfolioId } from '../store/slices/portfolio.slice.ts';
import type { AuthState } from '../types/auth.ts';
import type { PortfolioResponse } from '../types/portfolio.ts';
import { useActivePortfolio } from './useActivePortfolio.ts';

const portfolio = (id: string): PortfolioResponse =>
  ({ id, name: id, baseCurrency: 'EUR', userId: 'u1', createdAt: '2026-01-01T00:00:00Z' }) as PortfolioResponse;

const auth: AuthState = {
  user: { id: 'u1', email: 'a@b.pl', firstName: 'A', lastName: 'B', role: 'USER', baseCurrency: 'EUR', createdAt: '' },
  isAuthenticated: true,
  isInitialized: true,
  loading: false,
  error: null,
};

describe('useActivePortfolio', () => {
  it('creates a localized default portfolio once when the list is empty', async () => {
    const created = portfolio('p-new');
    let list: PortfolioResponse[] = [];
    const calls = mockApi({
      'GET /api/portfolios': () => list,
      'POST /api/portfolios': () => {
        list = [created];
        return created;
      },
    });
    const { result } = renderHook(() => useActivePortfolio(), {
      wrapper: storeWrapper(makeStore({ auth })),
    });

    await waitFor(() => expect(result.current.activePortfolioId).toBe('p-new'));

    const posts = calls.filter((c) => c.method?.toUpperCase() === 'POST');
    expect(posts).toHaveLength(1);
    expect(posts[0].data).toEqual({ name: 'Main', baseCurrency: 'EUR' });
  });

  it('selects the active portfolio from redux state and falls back to the first one', async () => {
    mockApi({
      'GET /api/portfolios': () => [portfolio('p1'), portfolio('p2')],
    });
    const store = makeStore({ auth });
    store.dispatch(setActivePortfolioId('p2'));
    const { result } = renderHook(() => useActivePortfolio(), {
      wrapper: storeWrapper(store),
    });

    await waitFor(() => expect(result.current.activePortfolioId).toBe('p2'));
    expect(result.current.portfolios).toHaveLength(2);
  });

  it('reports a failed default portfolio creation without retrying until refetchPortfolios is called', async () => {
    let failCreate = true;
    let list: PortfolioResponse[] = [];
    const created = portfolio('p-retry');
    const calls = mockApi({
      'GET /api/portfolios': () => list,
      'POST /api/portfolios': () => {
        if (failCreate) return new Error('boom');
        list = [created];
        return created;
      },
    });
    const { result } = renderHook(() => useActivePortfolio(), {
      wrapper: storeWrapper(makeStore({ auth })),
    });

    await waitFor(() => expect(result.current.portfolioError).toBeDefined());
    expect(calls.filter((c) => c.method?.toUpperCase() === 'POST')).toHaveLength(1);

    failCreate = false;
    await act(async () => {
      await result.current.refetchPortfolios();
    });

    await waitFor(() => expect(result.current.activePortfolioId).toBe('p-retry'));
  });
});
