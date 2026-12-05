import { describe, expect, it } from 'vitest';
import { formatUtcDate, normalizeChartDateStr, standardizeDate } from './dates.ts';

describe('domain/dates', () => {
  it('preserves exact day in normalizeChartDateStr and formatUtcDate', () => {
    expect(normalizeChartDateStr({ year: 2026, month: 4, day: 15 })).toBe('2026-04-15');
    expect(normalizeChartDateStr(Date.UTC(2026, 3, 15) / 1000)).toBe('2026-04-15');
    expect(
      formatUtcDate('2026-01-01T00:00:00Z', 'en-US', {
        year: 'numeric',
        month: '2-digit',
        day: '2-digit',
      })
    ).toBe('01/01/2026');
  });

  it('standardizeDate keeps ISO dates verbatim and formats Date inputs in local time', () => {
    expect(standardizeDate('2026-01-01T23:30:00-05:00')).toBe('2026-01-01');
    expect(standardizeDate(new Date(2026, 0, 31, 23, 30))).toBe('2026-01-31');
    expect(standardizeDate(new Date(2026, 2, 1, 0, 30).getTime())).toBe('2026-03-01');
    expect(standardizeDate('not a date')).toBe('not a date');
  });
});
