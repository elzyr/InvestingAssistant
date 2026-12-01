import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import axios from 'axios';
import { configureStore } from '@reduxjs/toolkit';
import portfolioReducer, { resetPortfolio, setActivePortfolioId } from './portfolio.slice.ts';
import authReducer from './auth.slice.ts';
import apiClient, {
  getAccessToken,
  refreshAuthResponse,
  setAccessToken,
} from '../../api/client.ts';
import { baseApi } from '../../api/baseApi.ts';
import { checkAuthThunk, loginThunk, logoutThunk } from '../thunks/auth.thunk.ts';

describe('portfolioSlice & authSlice', () => {
  it('stores and resets the active portfolio id', () => {
    const selected = portfolioReducer(undefined, setActivePortfolioId('p1'));
    assert.strictEqual(selected.activePortfolioId, 'p1');
    assert.strictEqual(portfolioReducer(selected, resetPortfolio()).activePortfolioId, null);
  });

  it('clears auth and portfolio state on logoutThunk.rejected as well as fulfilled', () => {
    const selected = portfolioReducer(undefined, setActivePortfolioId('p1'));
    for (const type of [logoutThunk.rejected.type, logoutThunk.fulfilled.type]) {
      assert.strictEqual(portfolioReducer(selected, { type }).activePortfolioId, null);
    }

    const loggedInAuth = {
      user: { id: 'u1', email: 'a@b.pl', firstName: 'A', lastName: 'B', role: 'USER', baseCurrency: 'PLN', createdAt: '' },
      isAuthenticated: true,
      isInitialized: true,
      loading: false,
      error: 'err',
    };
    const resetAuthState = authReducer(loggedInAuth, { type: logoutThunk.rejected.type });
    assert.strictEqual(resetAuthState.user, null);
    assert.strictEqual(resetAuthState.isAuthenticated, false);
    assert.strictEqual(resetAuthState.error, null);
  });

  it('ignores stale checkAuthThunk rejection after login and prevents logout refresh race from restoring access token', async () => {
    const store = configureStore({
      reducer: {
        auth: authReducer,
        portfolio: portfolioReducer,
        [baseApi.reducerPath]: baseApi.reducer,
      },
      middleware: (getDefaultMiddleware) => getDefaultMiddleware().concat(baseApi.middleware),
    });

    store.dispatch({
      type: loginThunk.fulfilled.type,
      payload: {
        accessToken: 'fresh-login-token',
        user: { id: 'u1', email: 'user@example.com', defaultCurrency: 'PLN' },
      },
    });
    store.dispatch(setActivePortfolioId('p1'));

    store.dispatch({
      type: checkAuthThunk.rejected.type,
      payload: null,
    });

    assert.strictEqual(store.getState().auth.isAuthenticated, true);
    assert.strictEqual(store.getState().auth.user?.id, 'u1');
    assert.strictEqual(store.getState().portfolio.activePortfolioId, 'p1');

    const origGlobalAdapter = axios.defaults.adapter;
    const origClientAdapter = apiClient.defaults.adapter;
    let resolveRefresh;
    const refreshPending = new Promise((resolve) => {
      resolveRefresh = resolve;
    });

    const mockAdapter = async (config) => {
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
      assert.strictEqual(getAccessToken(), null);

      resolveRefresh();
      await inflightRefresh;
      assert.strictEqual(getAccessToken(), null);
    } finally {
      setAccessToken(null);
      axios.defaults.adapter = origGlobalAdapter;
      apiClient.defaults.adapter = origClientAdapter;
    }
  });

});
