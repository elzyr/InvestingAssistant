import apiClient from '../api/client.ts';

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
};
