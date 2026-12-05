import { describe, expect, it } from 'vitest';
import { partitionInstruments } from './instrumentSearch.ts';
import { makeInstrument } from '../test/fixtures.ts';

describe('partitionInstruments', () => {
  const inst1 = makeInstrument({ id: '1', symbol: 'VWCE', name: 'Vanguard FTSE All-World', type: 'ETF', currency: 'EUR' });
  const inst2 = makeInstrument({ id: '2', symbol: 'VUAA', name: 'Vanguard S&P 500', type: 'ETF', currency: 'USD' });
  const inst3 = makeInstrument({ id: '3', symbol: 'EDO0134', name: 'Obligacje EDO 10-letnie', type: 'BOND', currency: 'PLN' });
  const inst4 = makeInstrument({ id: '4', symbol: 'AAPL', name: 'Apple Inc.', type: 'STOCK', currency: 'USD' });

  it('partitions into sorted yourInstruments and allInstruments', () => {
    const result = partitionInstruments({
      catalogInstruments: [inst1, inst2, inst3, inst4],
      ownedInstrumentIds: new Set(['1', '3']),
      ownedSymbols: new Set(['VWCE', 'EDO0134']),
    });

    expect(result.yourInstruments.map((i) => i.symbol)).toEqual(['EDO0134', 'VWCE']);
    expect(result.allInstruments.map((i) => i.symbol)).toEqual(['AAPL', 'VUAA']);
  });

  it('deduplicates owned and catalog lists and falls back to symbol ownership matching', () => {
    const altInst1 = makeInstrument({ id: 'alt-1', symbol: 'VWCE', name: 'Vanguard FTSE', type: 'ETF', currency: 'EUR' });
    const result = partitionInstruments({
      catalogInstruments: [altInst1, inst1, inst2],
      ownedInstruments: [inst1, inst3],
      ownedInstrumentIds: new Set(['3']),
      ownedSymbols: new Set(['VWCE', 'EDO0134']),
    });

    expect(result.yourInstruments.map((i) => i.symbol)).toEqual(['EDO0134', 'VWCE']);
    expect(result.allInstruments.map((i) => i.symbol)).toEqual(['VUAA']);
  });

  it('filters case-insensitively by symbol, name or type and handles empty inputs', () => {
    const byName = partitionInstruments({
      catalogInstruments: [inst1, inst2, inst3, inst4],
      ownedInstrumentIds: new Set(['1']),
      ownedSymbols: new Set(['VWCE']),
      query: 'vanguard',
    });
    expect(byName.yourInstruments.map((i) => i.symbol)).toEqual(['VWCE']);
    expect(byName.allInstruments.map((i) => i.symbol)).toEqual(['VUAA']);

    const byType = partitionInstruments({ catalogInstruments: [inst1, inst3], query: 'bond' });
    expect(byType.allInstruments.map((i) => i.symbol)).toEqual(['EDO0134']);

    expect(partitionInstruments({ catalogInstruments: [], query: 'none' })).toEqual({
      yourInstruments: [],
      allInstruments: [],
    });
  });
});
