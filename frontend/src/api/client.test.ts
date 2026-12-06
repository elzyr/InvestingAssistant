import { afterEach, describe, expect, it } from 'vitest';
import axios, { type AxiosAdapter, type AxiosResponse, type InternalAxiosRequestConfig } from 'axios';
import apiClient, {
  extractApiErrorMessage,
  getAccessToken,
  refreshAuthResponse,
  setAccessToken,
} from './client.ts';

const originalGlobalAdapter = axios.defaults.adapter;
const originalClientAdapter = apiClient.defaults.adapter;

const ok = (config: InternalAxiosRequestConfig, data: unknown): AxiosResponse => ({ data, status: 200, statusText: 'OK', headers: {}, config });

const failure = (config: InternalAxiosRequestConfig, status: number, data: unknown = {}) =>
  new axios.AxiosError('Request failed', 'ERR_BAD_REQUEST', config, null, {
    status, data, headers: {}, config, statusText: 'Error',
  });

const useAdapter = (adapter: AxiosAdapter) => {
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

    expect(calls).toBe(2);
    expect(getAccessToken()).toBe('second-tab');
  });

  it('does not retry a rejected refresh by default', async () => {
    let calls = 0;
    useAdapter(async (config) => {
      calls += 1;
      throw failure(config, 401);
    });

    await expect(refreshAuthResponse({ retryOn401: false })).rejects.toBeDefined();

    expect(calls).toBe(1);
  });

  it('starts a new refresh after the session changed and ignores the stale result', async () => {
    const resolvers: Array<(accessToken: string) => void> = [];
    useAdapter((config) => new Promise((resolve) => {
      resolvers.push((accessToken) => resolve(ok(config, { accessToken })));
    }));

    const stale = refreshAuthResponse();
    await new Promise((resolve) => setTimeout(resolve, 0));
    setAccessToken('fresh-login');
    const fresh = refreshAuthResponse();
    await new Promise((resolve) => setTimeout(resolve, 0));

    expect(fresh).not.toBe(stale);
    resolvers[0]('stale-token');
    await stale;
    expect(getAccessToken()).toBe('fresh-login');
    expect(refreshAuthResponse()).toBe(fresh);
    resolvers[1]('fresh-token');
    await fresh;
    expect(getAccessToken()).toBe('fresh-token');
  });

  it('does not replay a request when the session changed during its refresh', async () => {
    let apiCalls = 0;
    useAdapter(async (config) => {
      if (config.url?.includes('/api/auth/refresh')) {
        setAccessToken('other-session');
        return ok(config, { accessToken: 'stale-token' });
      }
      apiCalls += 1;
      throw failure(config, 401);
    });

    await expect(apiClient.get('/api/portfolios')).rejects.toBeDefined();

    expect(apiCalls).toBe(1);
    expect(getAccessToken()).toBe('other-session');
  });

  it('reads FastAPI detail strings and ignores validation lists', () => {
    const config = {} as InternalAxiosRequestConfig;
    expect(extractApiErrorMessage(failure(config, 503, { detail: 'provider down' }), 'fallback')).toBe('provider down');
    expect(extractApiErrorMessage(failure(config, 422, { detail: [{ msg: 'bad' }] }), 'fallback')).toBe('fallback');
  });

  it('sends Accept-Language header matching the active i18n language', async () => {
    let seenLang: unknown;
    useAdapter(async (config) => {
      seenLang = config.headers['Accept-Language'];
      return ok(config, []);
    });

    await apiClient.get('/api/friends');
    expect(seenLang).toBe('en');
  });
});
