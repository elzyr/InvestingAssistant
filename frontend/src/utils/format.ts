const numberFormats = new Map<string, Intl.NumberFormat>();

function numberFormat(locale: string | undefined, options: Intl.NumberFormatOptions): Intl.NumberFormat {
  const normalizedOptions: Intl.NumberFormatOptions =
    locale?.startsWith('pl') && options.useGrouping === undefined
      ? { ...options, useGrouping: 'always' }
      : options;
  const key = `${locale ?? ''}|${JSON.stringify(normalizedOptions)}`;
  let fmt = numberFormats.get(key);
  if (!fmt) {
    fmt = new Intl.NumberFormat(locale, normalizedOptions);
    numberFormats.set(key, fmt);
  }
  return fmt;
}

export function formatNumber(
  value: number,
  locale?: string,
  options: Intl.NumberFormatOptions = {}
): string {
  return numberFormat(locale, options).format(value);
}

function groupWithSpaces(absInt: number): string {
  return formatNumber(absInt, 'en-US', { maximumFractionDigits: 0 }).replace(/,/g, ' ');
}

export function normalizeZero(val: number): number {
  return Object.is(val, -0) || Math.abs(val) < 1e-9 ? 0 : val;
}

export function sanitizeNearZero(val: number, threshold = 0.005): number {
  return Math.abs(val) < threshold ? 0 : val;
}

export function formatNumberWithSpaces(val: number): string {
  const rounded = normalizeZero(Math.round(val));
  return `${rounded < 0 ? '-' : ''}${groupWithSpaces(Math.abs(rounded))}`;
}

export function formatSignedNumberWithSpaces(val: number): string {
  const formatted = formatNumberWithSpaces(val);
  return formatted.startsWith('-') || formatted === '0' ? formatted : `+${formatted}`;
}

export function formatCompactNumber(val: number, locale = 'pl-PL', signed = false): string {
  const clean = normalizeZero(val);
  const abs = Math.abs(clean);
  if (Math.round(abs) === 0) return '0';

  const sign = clean > 0 && signed ? '+' : clean < 0 ? '-' : '';
  const unit = (divisor: number, suffix: 'k' | 'M') => {
    const scaled = abs / divisor;
    const maxDigits = scaled >= 100 ? 0 : scaled >= 10 ? 1 : 2;
    return `${sign}${formatNumber(scaled, locale, { minimumFractionDigits: 0, maximumFractionDigits: maxDigits })}${suffix}`;
  };

  if (abs >= 1_000_000) return unit(1_000_000, 'M');
  if (Math.round(abs) >= 1_000) return unit(1_000, 'k');
  return `${sign}${formatNumber(Math.round(abs), locale, { maximumFractionDigits: 0 })}`;
}

export function formatSignedFixedPercent(
  pct: number,
  decimals = 1,
  plusForZero = true,
  locale?: string
): string {
  const factor = Math.pow(10, decimals);
  const rounded = normalizeZero(Math.round(pct * factor) / factor);
  const sign = rounded > 0 || (rounded === 0 && plusForZero) ? '+' : rounded < 0 ? '-' : '';
  const digits = locale
    ? formatNumber(Math.abs(rounded), locale, {
        minimumFractionDigits: decimals,
        maximumFractionDigits: decimals,
      })
    : Math.abs(rounded).toFixed(decimals);
  return `${sign}${digits}%`;
}

export function formatMoney(amount: number, currency: string, showSign = false): string {
  return `${showSign ? formatSignedNumberWithSpaces(amount) : formatNumberWithSpaces(amount)} ${currency}`;
}

export function formatCurrency(
  amount: number,
  forceSign = false,
  currency = 'PLN',
  locale = 'pl-PL'
): string {
  const clean = sanitizeNearZero(amount);
  const formatted = formatNumber(Math.abs(clean), locale, {
    style: 'currency',
    currency,
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });
  if (clean < 0) return `-${formatted}`;
  if (forceSign && clean > 0) return `+${formatted}`;
  return formatted;
}

export function formatPercent(
  pct: number,
  forceSign = false,
  decimals = 2,
  locale = 'pl-PL'
): string {
  const clean = sanitizeNearZero(pct, 0.5 / Math.pow(10, decimals));
  const formatted = `${formatNumber(Math.abs(clean), locale, {
    minimumFractionDigits: decimals,
    maximumFractionDigits: decimals,
  })}%`;
  if (clean < 0) return `-${formatted}`;
  if (forceSign && clean > 0) return `+${formatted}`;
  return formatted;
}

export function formatSignedPercentPoints(
  val: number,
  decimals = 2,
  locale?: string
): string {
  return formatSignedFixedPercent(val, decimals, true, locale).replace('%', ' pp');
}

export function getValueColorClass(val: number, threshold = 0.005): string {
  const clean = sanitizeNearZero(val, threshold);
  if (clean > 0) return 'text-emerald-400';
  if (clean < 0) return 'text-rose-400';
  return 'text-slate-400';
}

export function toLocale(language: string): string {
  return language.startsWith('en') ? 'en-US' : 'pl-PL';
}
