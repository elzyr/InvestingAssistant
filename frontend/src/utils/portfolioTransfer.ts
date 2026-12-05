import type { PortfolioTransferPayload } from '../types/portfolio.ts';

export const MAX_PORTFOLIO_IMPORT_BYTES = 1024 * 1024;

export function parsePortfolioTransferJson(raw: string): PortfolioTransferPayload | null {
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    return null;
  }

  if (!parsed || typeof parsed !== 'object') {
    return null;
  }

  const candidate = parsed as Partial<PortfolioTransferPayload>;
  if (
    candidate.version !== 1 ||
    !candidate.portfolio ||
    typeof candidate.portfolio !== 'object' ||
    typeof candidate.portfolio.name !== 'string' ||
    !candidate.portfolio.name.trim() ||
    typeof candidate.portfolio.baseCurrency !== 'string' ||
    !Array.isArray(candidate.transactions)
  ) {
    return null;
  }

  return candidate as PortfolioTransferPayload;
}

export function downloadPortfolioJson(
  payload: PortfolioTransferPayload,
  portfolioName?: string
): void {
  const safeName =
    (portfolioName ?? payload.portfolio.name)
      .trim()
      .toLowerCase()
      .replace(/[^a-z0-9_-]+/g, '-')
      .replace(/^-+|-+$/g, '') || 'portfolio';
  const dateStamp = new Date().toISOString().slice(0, 10);
  const blob = new Blob([JSON.stringify(payload, null, 2)], { type: 'application/json' });
  const url = URL.createObjectURL(blob);

  const link = document.createElement('a');
  link.href = url;
  link.download = `${safeName}-${dateStamp}.json`;
  document.body.appendChild(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}
