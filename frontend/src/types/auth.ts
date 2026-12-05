export type Currency = 'USD' | 'EUR' | 'PLN' | 'GBP' | 'CHF';
export const SUPPORTED_CURRENCIES: readonly Currency[] = ['PLN', 'EUR', 'USD', 'GBP', 'CHF'];
type Role = 'USER' | 'ADMIN';

export interface LoginRequest {
  email: string;
  password: string;
}

export interface RegisterRequest {
  email: string;
  password: string;
  firstName: string;
  lastName: string;
  baseCurrency: Currency;
  inviteCode: string;
}

export interface AuthResponse {
  accessToken: string;

  tokenType: string;
  expiresIn: number;
  user: UserProfileResponse;
}

export interface UserProfileResponse {
  id: string;
  email: string;
  firstName: string;
  lastName: string;
  role: Role;
  baseCurrency: Currency;
  createdAt: string;
}

export interface AuthState {
  user: UserProfileResponse | null;

  isAuthenticated: boolean;
  isInitialized: boolean;
  loading: boolean;
  error: string | null;
}
