import { createAsyncThunk } from '@reduxjs/toolkit';
import type { AuthResponse, LoginRequest, RegisterRequest, UserProfileResponse } from '../../types/auth.ts';
import { baseApi } from '../../api/baseApi.ts';
import apiClient, {
  extractApiErrorMessage,
  getAuthEpoch,
  refreshAuthResponse,
  setAccessToken,
} from '../../api/client.ts';

function applyAuthToken(authData: AuthResponse): UserProfileResponse {
  setAccessToken(authData.accessToken);
  return authData.user;
}

export const loginThunk = createAsyncThunk<
  UserProfileResponse,
  LoginRequest,
  { rejectValue: string }
>('auth/login', async (credentials, { rejectWithValue }) => {
  try {
    const { data } = await apiClient.post<AuthResponse>('/api/auth/login', credentials);
    return applyAuthToken(data);
  } catch (error) {
    return rejectWithValue(extractApiErrorMessage(error, 'auth.errors.defaultLoginError'));
  }
});

export const registerThunk = createAsyncThunk<
  UserProfileResponse,
  RegisterRequest,
  { rejectValue: string }
>('auth/register', async (credentials, { rejectWithValue }) => {
  try {
    const { data } = await apiClient.post<AuthResponse>('/api/auth/register', credentials);
    return applyAuthToken(data);
  } catch (error) {
    return rejectWithValue(extractApiErrorMessage(error, 'auth.errors.defaultRegisterError'));
  }
});

export const checkAuthThunk = createAsyncThunk<
  UserProfileResponse,
  void,
  { rejectValue: null }
>('auth/checkAuth', async (_, { rejectWithValue }) => {
  const startEpoch = getAuthEpoch();
  try {
    const authData = await refreshAuthResponse({ retryOn401: false });
    if (getAuthEpoch() !== startEpoch) {
      return rejectWithValue(null);
    }
    return applyAuthToken(authData);
  } catch {
    setAccessToken(null, startEpoch);
    return rejectWithValue(null);
  }
});

export const logoutThunk = createAsyncThunk<void, void>('auth/logout', async (_, { dispatch }) => {
  setAccessToken(null);
  try {
    await apiClient.post('/api/auth/logout');
  } finally {
    dispatch(baseApi.util.resetApiState());
  }
});
