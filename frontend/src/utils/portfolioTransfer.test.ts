import { describe, expect, it } from 'vitest';
import { parsePortfolioTransferJson } from './portfolioTransfer.ts';

describe('parsePortfolioTransferJson', () => {
  it('parses valid v1 export payload', () => {
    const raw = JSON.stringify({
      version: 1,
      portfolio: { name: 'Główny', baseCurrency: 'PLN' },
      instruments: [],
      transactions: [],
    });

    const parsed = parsePortfolioTransferJson(raw);

    expect(parsed).not.toBeNull();
    expect(parsed?.portfolio.name).toBe('Główny');
  });

  it('rejects invalid JSON or missing required fields', () => {
    expect(parsePortfolioTransferJson('{bad')).toBeNull();
    expect(parsePortfolioTransferJson(JSON.stringify({ version: 2 }))).toBeNull();
    expect(
      parsePortfolioTransferJson(
        JSON.stringify({
          version: 1,
          portfolio: { name: ' ', baseCurrency: 'PLN' },
          transactions: [],
        })
      )
    ).toBeNull();
  });
});
