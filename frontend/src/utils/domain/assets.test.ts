import { describe, expect, it } from 'vitest';
import { isBondItem, parseBondSeriesMetadata } from './assets.ts';
import { BOND_FAMILIES, makeInstrument } from '../../test/fixtures.ts';

describe('domain/assets', () => {
  it('detects bond items vs equities', () => {
    expect(isBondItem({ bondRate: 5.5 })).toBe(true);
    expect(isBondItem({ seriesName: 'EDO' })).toBe(true);
    expect(isBondItem({}, makeInstrument({ type: 'BOND', symbol: 'PL_BOND_1' }))).toBe(true);
    expect(isBondItem({ bondRate: 5.5, seriesName: 'ROS0132' }, makeInstrument({ type: 'ETF', symbol: 'VWCE.DE' }))).toBe(false);
    expect(isBondItem({}, makeInstrument({ type: 'STOCK', symbol: 'AAPL' }))).toBe(false);
  });

  it('parses bond series code metadata including year rollover and invalid codes', () => {
    expect(parseBondSeriesMetadata('edo0534', BOND_FAMILIES)).toStrictEqual({
      tenure: 120,
      rateType: 'CPI',
      issueDate: '2024-05-01',
    });
    expect(parseBondSeriesMetadata('OTS0325', BOND_FAMILIES)).toStrictEqual({
      tenure: 3,
      rateType: 'FIXED',
      issueDate: '2024-12-01',
    });
    expect(parseBondSeriesMetadata('ROR0126', BOND_FAMILIES)?.rateType).toBe('NBP_REF');
    expect(parseBondSeriesMetadata('INVALID', BOND_FAMILIES)).toBe(null);
    expect(parseBondSeriesMetadata('EDO0534', [])).toBe(null);
  });
});
