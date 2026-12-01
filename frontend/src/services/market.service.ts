import apiClient from '../api/client.ts';
import type {
  PortfolioStatsRequest,
  PortfolioStatsResponse,
} from '../types/analytics.types.ts';

export interface PriceQuote {
  symbol: string;
  price: number | null;
  previousClose?: number;
  change?: number;
  changePercent?: number;
  currency: string;
  source: string;
  isUnavailable?: boolean;
}

export const marketService = {
  async getPrice(symbol: string, signal?: AbortSignal): Promise<PriceQuote> {
    const response = await apiClient.get<PriceQuote>(
      `/api/market/prices/${encodeURIComponent(symbol)}`,
      { signal }
    );
    return response.data;
  },

  async getPortfolioStats(
    request: PortfolioStatsRequest,
    signal?: AbortSignal
  ): Promise<PortfolioStatsResponse> {
    const response = await apiClient.post<PortfolioStatsResponse>(
      '/api/market/analytics/portfolio-stats',
      request,
      { signal }
    );
    return response.data;
  },
};
