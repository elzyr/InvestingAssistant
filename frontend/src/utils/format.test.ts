import { describe, expect, it } from 'vitest';
import {
  formatCompactNumber,
  formatNumberWithSpaces,
  formatCurrency,
  formatPercent,
  formatSignedFixedPercent,
  formatSignedNumberWithSpaces,
  formatSignedPercentPoints,
} from './format.ts';

describe('format', () => {
  it('never formats near-zero negative numbers with -0 or +-0', () => {
    expect(formatNumberWithSpaces(-0.4)).toBe('0');
    expect(formatSignedNumberWithSpaces(-0.4)).toBe('0');
    expect(formatSignedNumberWithSpaces(0)).toBe('0');
    expect(formatSignedFixedPercent(-0.001, 2)).toBe('+0.00%');
    expect(formatSignedFixedPercent(-0.04, 1, false)).toBe('0.0%');

    const pln = formatCurrency(-0.001, true, 'PLN');
    expect(!pln.includes('-0')).toBeTruthy();

    const pct2 = formatPercent(-0.001, true);
    expect(!pct2.includes('-0')).toBeTruthy();

    const pct1 = formatPercent(-0.04, true, 1);
    expect(!pct1.includes('-0')).toBeTruthy();
  });

  it('formats signed percentage points cleanly for near-zero values', () => {
    expect(formatSignedPercentPoints(1.234, 2)).toBe('+1.23 pp');
    expect(formatSignedPercentPoints(-0.001, 2)).toBe('+0.00 pp');
  });

  it('formats compact chart axis numbers with k and M suffixes', () => {
    expect(formatCompactNumber(0, 'pl-PL')).toBe('0');
    expect(formatCompactNumber(-0.4, 'pl-PL')).toBe('0');
    expect(formatCompactNumber(450, 'pl-PL')).toBe('450');
    expect(formatCompactNumber(38000, 'pl-PL')).toBe('38k');
    expect(formatCompactNumber(38500, 'pl-PL')).toBe('38,5k');
    expect(formatCompactNumber(38500, 'en-US')).toBe('38.5k');
    expect(formatCompactNumber(12500, 'pl-PL', true)).toBe('+12,5k');
    expect(formatCompactNumber(-5200, 'pl-PL', true)).toBe('-5,2k');
    expect(formatCompactNumber(1250000, 'pl-PL')).toBe('1,25M');
    expect(formatCompactNumber(2500000, 'en-US')).toBe('2.5M');
  });
});
