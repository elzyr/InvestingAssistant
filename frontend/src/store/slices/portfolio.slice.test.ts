import { describe, expect, it } from 'vitest';
import axios, { type AxiosAdapter } from 'axios';
import type { AuthState } from '../../types/auth.ts';
import portfolioReducer, { resetPortfolio, setActivePortfolioId } from './portfolio.slice.ts';
import authReducer from './auth.slice.ts';
import apiClient, {
  getAccessToken,
  refreshAuthResponse,
  setAccessToken,
} from '../../api/client.ts';
import { makeStore } from '../../test/renderWithProviders.tsx';
import { checkAuthThunk, loginThunk, logoutThunk } from '../thunks/auth.thunk.ts';

describe('portfolioSlice & authSlice', () => {
  it('resetPortfolio clears the active portfolio', () => {
    const selected = portfolioReducer(undefined, setActivePortfolioId('p1'));
    expect(portfolioReducer(selected, resetPortfolio()).activePortfolioId).toBe(null);
  });

  it('clears auth and portfolio state on logoutThunk.rejected as well as fulfilled', () => {
    const selected = portfolioReducer(undefined, setActivePortfolioId('p1'));
    for (const type of [logoutThunk.rejected.type, logoutThunk.fulfilled.type]) {
      expect(portfolioReducer(selected, { type }).activePortfolioId).toBe(null);
    }

    const loggedInAuth: AuthState = {
      user: { id: 'u1', email: 'a@b.pl', firstName: 'A', lastName: 'B', role: 'USER', baseCurrency: 'PLN', createdAt: '' },
      isAuthenticated: true,
      isInitialized: true,
      loading: false,
      error: 'err',
    };
    const resetAuthState = authReducer(loggedInAuth, { type: logoutThunk.rejected.type });
    expect(resetAuthState.user).toBe(null);
    expect(resetAuthState.isAuthenticated).toBe(false);
    expect(resetAuthState.error).toBe(null);
  });

  it('ignores stale checkAuthThunk rejection after login and prevents logout refresh race from restoring access token', async () => {
    const store = makeStore();

    store.dispatch({
      type: loginThunk.fulfilled.type,
      payload: { id: 'u1', email: 'user@example.com', defaultCurrency: 'PLN' },
    });
    store.dispatch(setActivePortfolioId('p1'));

    store.dispatch({
      type: checkAuthThunk.rejected.type,
      payload: null,
    });

    expect(store.getState().auth.isAuthenticated).toBe(true);
    expect(store.getState().auth.user?.id).toBe('u1');
    expect(store.getState().portfolio.activePortfolioId).toBe('p1');

    const origGlobalAdapter = axios.defaults.adapter;
    const origClientAdapter = apiClient.defaults.adapter;
    let resolveRefresh: () => void = () => {};
    const refreshPending = new Promise<void>((resolve) => {
      resolveRefresh = resolve;
    });

    const mockAdapter: AxiosAdapter = async (config) => {
      if (config.url?.includes('/api/auth/refresh')) {
        await refreshPending;
        return {
          data: {
            accessToken: 'stale-refreshed-token',
            user: { id: 'u1', email: 'user@example.com', defaultCurrency: 'PLN' },
          },
          status: 200,
          statusText: 'OK',
          headers: {},
          config,
        };
      }
      if (config.url?.includes('/api/auth/logout')) {
        return {
          data: null,
          status: 204,
          statusText: 'No Content',
          headers: {},
          config,
        };
      }
      throw new Error(`Unexpected request: ${config.url}`);
    };

    axios.defaults.adapter = mockAdapter;
    apiClient.defaults.adapter = mockAdapter;
    setAccessToken('active-session-token');
    try {
      const inflightRefresh = refreshAuthResponse().catch(() => null);
      await store.dispatch(logoutThunk());
      expect(getAccessToken()).toBe(null);

      resolveRefresh();
      await inflightRefresh;
      expect(getAccessToken()).toBe(null);
    } finally {
      setAccessToken(null);
      axios.defaults.adapter = origGlobalAdapter;
      apiClient.defaults.adapter = origClientAdapter;
    }
  });

});
