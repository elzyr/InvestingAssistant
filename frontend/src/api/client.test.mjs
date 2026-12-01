import { afterEach, describe, it } from 'node:test';
import assert from 'node:assert/strict';
import axios from 'axios';
import { configureStore } from '@reduxjs/toolkit';
import authReducer from '../store/slices/auth.slice.ts';
import { loginThunk, registerThunk } from '../store/thunks/auth.thunk.ts';
import apiClient, {
  extractApiErrorMessage,
  getAccessToken,
  refreshAuthResponse,
  setAccessToken,
} from './client.ts';

const originalGlobalAdapter = axios.defaults.adapter;
const originalClientAdapter = apiClient.defaults.adapter;

const ok = (config, data) => ({ data, status: 200, statusText: 'OK', headers: {}, config });

const failure = (config, status, data = {}) =>
  new axios.AxiosError('Request failed', 'ERR_BAD_REQUEST', config, null, {
    status, data, headers: {}, config, statusText: 'Error',
  });

const useAdapter = (adapter) => {
  axios.defaults.adapter = adapter;
  apiClient.defaults.adapter = adapter;
};

describe('api client', () => {
  afterEach(() => {
    setAccessToken(null);
    axios.defaults.adapter = originalGlobalAdapter;
    apiClient.defaults.adapter = originalClientAdapter;
  });

  it('retries a refresh once when another tab has just rotated the token', async () => {
    let calls = 0;
    useAdapter(async (config) => {
      calls += 1;
      if (calls === 1) throw failure(config, 401);
      return ok(config, { accessToken: 'second-tab' });
    });

    await refreshAuthResponse({ retryOn401: true });

    assert.strictEqual(calls, 2);
    assert.strictEqual(getAccessToken(), 'second-tab');
  });

  it('does not retry a rejected refresh by default', async () => {
    let calls = 0;
    useAdapter(async (config) => {
      calls += 1;
      throw failure(config, 401);
    });

    await assert.rejects(refreshAuthResponse({ retryOn401: false }));

    assert.strictEqual(calls, 1);
  });

  it('starts a new refresh after the session changed and ignores the stale result', async () => {
    const resolvers = [];
    useAdapter((config) => new Promise((resolve) => {
      resolvers.push((accessToken) => resolve(ok(config, { accessToken })));
    }));

    const stale = refreshAuthResponse();
    await new Promise((resolve) => setImmediate(resolve));
    setAccessToken('fresh-login');
    const fresh = refreshAuthResponse();
    await new Promise((resolve) => setImmediate(resolve));

    assert.notStrictEqual(fresh, stale);
    resolvers[0]('stale-token');
    await stale;
    assert.strictEqual(getAccessToken(), 'fresh-login');
    assert.strictEqual(refreshAuthResponse(), fresh);
    resolvers[1]('fresh-token');
    await fresh;
    assert.strictEqual(getAccessToken(), 'fresh-token');
  });

  it('does not replay a request when the session changed during its refresh', async () => {
    let apiCalls = 0;
    useAdapter(async (config) => {
      if (config.url.includes('/api/auth/refresh')) {
        setAccessToken('other-session');
        return ok(config, { accessToken: 'stale-token' });
      }
      apiCalls += 1;
      throw failure(config, 401);
    });

    await assert.rejects(apiClient.get('/api/portfolios'));

    assert.strictEqual(apiCalls, 1);
    assert.strictEqual(getAccessToken(), 'other-session');
  });

  it('reads FastAPI detail strings and ignores validation lists', () => {
    const config = {};
    assert.strictEqual(
      extractApiErrorMessage(failure(config, 503, { detail: 'provider down' }), 'fallback'),
      'provider down'
    );
    assert.strictEqual(
      extractApiErrorMessage(failure(config, 422, { detail: [{ msg: 'bad' }] }), 'fallback', true),
      'fallback'
    );
  });

  it('marks auth as initialized after login and registration', () => {
    for (const thunk of [loginThunk, registerThunk]) {
      const store = configureStore({ reducer: { auth: authReducer } });
      store.dispatch({
        type: thunk.fulfilled.type,
        payload: { accessToken: 't', user: { id: 'u1' } },
      });
      assert.strictEqual(store.getState().auth.isInitialized, true);
    }
  });
});
