import type { BondFamilyResponse, BondRateType, InstrumentResponse } from '../../types/instrument.ts';

export const BOND_FAMILY_CODES = ['OTS', 'ROR', 'DOR', 'TOS', 'COI', 'ROS', 'EDO', 'ROD'] as const;

export function findKnownBondFamily(text?: string | null): string | null {
  if (!text) return null;
  const upper = text.toUpperCase();
  return BOND_FAMILY_CODES.find((code) => upper.includes(code)) ?? null;
}

export function isTradeableInstrument(inst: InstrumentResponse): boolean {
  return inst.type === 'ETF' || inst.type === 'BOND' || inst.type === 'STOCK';
}

export function isBondInstrument(inst?: { type?: string; symbol?: string } | null): boolean {
  if (!inst) return false;
  return inst.type === 'BOND' || Boolean(inst.symbol?.startsWith('PL_BOND'));
}

export function getInstrumentDisplayName(
  inst: { symbol?: string; name?: string | null; type?: string } | null | undefined,
  t: (key: string) => string
): string {
  if (!inst) return '';
  if (inst.symbol === 'PL_BOND' || (isBondInstrument(inst) && !inst.name)) {
    return t('dashboard.plBondGenericName');
  }
  return inst.name || inst.symbol || '';
}

export function isBondItem(
  item: {
    bondRate?: number | null;
    seriesName?: string | null;
  },
  inst?: InstrumentResponse
): boolean {
  if (inst?.type === 'ETF' || inst?.type === 'STOCK') {
    return false;
  }
  return Boolean(
    item.bondRate != null ||
      (item.seriesName && item.seriesName.length >= 3) ||
      isBondInstrument(inst) ||
      (inst && BOND_FAMILY_CODES.some((code) => inst.symbol.includes(code)))
  );
}

export function parseBondSeriesMetadata(
  val: string,
  families: readonly BondFamilyResponse[]
): {
  tenure: number;
  rateType: BondRateType;
  issueDate: string;
} | null {
  const match = val.toUpperCase().trim().match(/^([A-Z]{3})(\d{2})(\d{2})$/);
  if (!match) return null;

  const [, prefix, monthStr, yearStr] = match;
  const spec = families.find((f) => f.family === prefix);
  if (!spec) return null;

  const month = Math.min(12, Math.max(1, parseInt(monthStr, 10)));
  const totalMaturityMonths = (2000 + parseInt(yearStr, 10)) * 12 + (month - 1);
  const totalIssueMonths = totalMaturityMonths - spec.termMonths;
  const issueYear = Math.floor(totalIssueMonths / 12);
  const issueMonth = (totalIssueMonths % 12) + 1;
  const mm = String(issueMonth).padStart(2, '0');

  return {
    tenure: spec.termMonths,
    rateType: spec.rateType,
    issueDate: `${issueYear}-${mm}-01`,
  };
}
