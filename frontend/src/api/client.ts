import axios, { AxiosError, type InternalAxiosRequestConfig } from 'axios';
import i18n from '../i18n/config.ts';
import type { AuthResponse } from '../types/auth.ts';

interface CustomAxiosRequestConfig extends InternalAxiosRequestConfig {
  _retry?: boolean;
}

const API_BASE_URL = import.meta.env?.VITE_API_BASE_URL || '';

let memoryToken: string | null = null;
let authEpoch = 0;
let onAuthExpiredCallback: (() => void) | null = null;

export const setOnAuthExpired = (callback: () => void): void => {
  onAuthExpiredCallback = callback;
};

export const getAuthEpoch = (): number => authEpoch;

export const setAccessToken = (token: string | null, expectedEpoch?: number): void => {
  if (expectedEpoch !== undefined && expectedEpoch !== authEpoch) {
    return;
  }
  if (expectedEpoch === undefined) {
    authEpoch += 1;
  }
  memoryToken = token;
};

export const getAccessToken = (): string | null => {
  return memoryToken;
};

export const apiClient = axios.create({
  baseURL: API_BASE_URL,
  timeout: 45000,
  headers: {
    'Content-Type': 'application/json',
  },
  withCredentials: true,
});

export function extractApiErrorMessage(error: unknown, fallback: string): string {
  if (axios.isAxiosError<{ message?: string; detail?: unknown }>(error)) {
    const data = error.response?.data;
    // FastAPI reports errors in `detail`, which is a list for validation failures
    const serverMessage =
      data?.message || (typeof data?.detail === 'string' ? data.detail : undefined);
    if (serverMessage) return serverMessage;
  }
  return fallback;
}

function resolveAcceptLanguage(): string {
  const active = i18n.resolvedLanguage || i18n.language || 'pl';
  return active.startsWith('en') ? 'en' : 'pl';
}

apiClient.interceptors.request.use(
  (config: InternalAxiosRequestConfig) => {
    const token = getAccessToken();
    if (token) {
      config.headers.Authorization = `Bearer ${token}`;
    }
    if (!config.headers['Accept-Language']) {
      config.headers['Accept-Language'] = resolveAcceptLanguage();
    }
    return config;
  },
  (error: AxiosError) => Promise.reject(error)
);

let refreshPromise: Promise<AuthResponse> | null = null;
let refreshPromiseEpoch: number | null = null;
const REFRESH_RETRY_DELAY_MS = 500;

const postRefresh = () =>
  axios.post<AuthResponse>(
    `${API_BASE_URL}/api/auth/refresh`,
    {},
    {
      withCredentials: true,
      timeout: 15000,
      headers: { 'Accept-Language': resolveAcceptLanguage() },
    }
  );

export const refreshAuthResponse = (
  options: { retryOn401?: boolean } = {}
): Promise<AuthResponse> => {
  // A refresh started before login or logout belongs to the previous session
  if (!refreshPromise || refreshPromiseEpoch !== authEpoch) {
    const requestEpoch = authEpoch;
    const pending: Promise<AuthResponse> = postRefresh()
      .catch(async (err) => {
        if (!options.retryOn401 || !axios.isAxiosError(err) || err.response?.status !== 401) throw err;
        // Another tab may have just rotated the cookie; retry once with the new one
        await new Promise((resolve) => setTimeout(resolve, REFRESH_RETRY_DELAY_MS));
        return postRefresh();
      })
      .then((res) => {
        const authData = res.data;
        setAccessToken(authData.accessToken, requestEpoch);
        return authData;
      })
      .catch((err) => {
        const status = axios.isAxiosError(err) ? err.response?.status : undefined;
        if ((status === 401 || status === 403) && requestEpoch === authEpoch) {
          setAccessToken(null);
          onAuthExpiredCallback?.();
        }
        return Promise.reject(err);
      })
      .finally(() => {
        if (refreshPromise === pending) {
          refreshPromise = null;
          refreshPromiseEpoch = null;
        }
      });
    refreshPromise = pending;
    refreshPromiseEpoch = requestEpoch;
  }
  return refreshPromise;
};

apiClient.interceptors.response.use(
  (response) => response,
  async (error: AxiosError) => {
    const originalRequest = error.config as CustomAxiosRequestConfig;

    if (error.response?.status === 401 && originalRequest && !originalRequest._retry) {
      if (originalRequest.url?.includes('/api/auth/')) {
        return Promise.reject(error);
      }

      originalRequest._retry = true;

      try {
        const epochBeforeRefresh = authEpoch;
        const authData = await refreshAuthResponse({ retryOn401: true });
        if (authEpoch !== epochBeforeRefresh) {
          return Promise.reject(error);
        }
        originalRequest.headers.Authorization = `Bearer ${authData.accessToken}`;
        return apiClient(originalRequest);
      } catch (refreshError) {
        return Promise.reject(refreshError);
      }
    }

    return Promise.reject(error);
  }
);

export default apiClient;
