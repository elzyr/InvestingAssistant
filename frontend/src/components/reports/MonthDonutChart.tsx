import React, { useState } from 'react';
import { useTranslation } from 'react-i18next';
import type { MonthlyCategoryBreakdown } from '../../types/reports.types.ts';
import { formatCurrency, formatPercent, toLocale } from '../../utils/format.ts';

interface MonthDonutChartProps {
  breakdown: MonthlyCategoryBreakdown[];
  totalValue: number;
  currency?: string;
}

export const MonthDonutChart: React.FC<MonthDonutChartProps> = ({
  breakdown,
  totalValue,
  currency = 'PLN',
}) => {
  const { t, i18n } = useTranslation();
  const locale = toLocale(i18n.language);
  const [hovered, setHovered] = useState<string | null>(null);

  if (breakdown.length === 0 || totalValue <= 0) {
    return (
      <div className="bg-zinc-900/50 border border-zinc-800/80 rounded-xl p-6 flex items-center justify-center text-zinc-500 text-sm">
        {t('reports.noStructureData')}
      </div>
    );
  }

  const activeItem = breakdown.find((item) => item.category === hovered);

  return (
    <div className="bg-zinc-900/50 border border-zinc-800/80 rounded-xl p-5 flex flex-col justify-between">
      <div>
        <div className="flex items-center justify-between mb-4">
          <div>
            <span className="text-xs font-semibold text-zinc-400 uppercase tracking-wider">
              {t('reports.structureTitle')}
            </span>
            <h3 className="text-sm font-medium text-zinc-200 mt-0.5">
              {t('reports.structureSubtitle')}
            </h3>
          </div>
          <div className="text-right font-mono">
            <span className="text-[11px] text-zinc-400 block">{t('reports.total')}</span>
            <span className="text-sm font-bold text-white tabular-nums">
              {formatCurrency(totalValue, false, currency, locale)}
            </span>
          </div>
        </div>

        <div className="space-y-1.5 my-3">
          <div className="h-4 w-full bg-zinc-950 rounded-md overflow-hidden flex p-0.5 gap-0.5 border border-zinc-800">
            {breakdown.map((item) => {
              const isHovered = hovered === item.category;
              return (
                <button
                  key={item.category}
                  type="button"
                  aria-pressed={isHovered}
                  aria-label={`${item.category}: ${formatPercent(item.sharePct, false, 2, locale)} (${formatCurrency(item.currentValue, false, currency, locale)})`}
                  style={{
                    width: `${Math.max(1, item.sharePct)}%`,
                    backgroundColor: item.color,
                  }}
                  onMouseEnter={() => setHovered(item.category)}
                  onMouseLeave={() => setHovered(null)}
                  onFocus={() => setHovered(item.category)}
                  onBlur={() => setHovered(null)}
                  onClick={() => setHovered((prev) => (prev === item.category ? null : item.category))}
                  className={`h-full rounded-sm transition-all duration-200 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-white ${
                    isHovered ? 'brightness-125 scale-y-110 shadow-lg' : 'hover:brightness-110'
                  }`}
                />
              );
            })}
          </div>

          <div className="h-4 flex items-center justify-between text-[11px] font-mono">
            {activeItem ? (
              <>
                <span className="text-zinc-200 font-medium">{activeItem.category}</span>
                <span className="text-sky-400 font-bold">
                  {formatPercent(activeItem.sharePct, false, 2, locale)} &bull; {formatCurrency(activeItem.currentValue, false, currency, locale)}
                </span>
              </>
            ) : (
              <>
                <span className="text-zinc-400">{t('reports.hoverSegment')}</span>
                <span className="text-zinc-400">{t('reports.totalAllocation')}</span>
              </>
            )}
          </div>
        </div>
      </div>

      <div className="mt-3 pt-3 border-t border-zinc-800/80 space-y-2">
        {breakdown.map((item) => {
          const isHovered = hovered === item.category;
          return (
            <button
              key={item.category}
              type="button"
              aria-pressed={isHovered}
              onMouseEnter={() => setHovered(item.category)}
              onMouseLeave={() => setHovered(null)}
              onFocus={() => setHovered(item.category)}
              onBlur={() => setHovered(null)}
              onClick={() => setHovered((prev) => (prev === item.category ? null : item.category))}
              className={`w-full text-left p-2.5 rounded-lg border transition cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 ${
                isHovered
                  ? 'bg-zinc-800/70 border-zinc-700'
                  : 'bg-zinc-950/40 border-zinc-800/50 hover:bg-zinc-800/30'
              }`}
            >
              <div className="flex items-center justify-between text-xs mb-1.5">
                <div className="flex items-center gap-2 min-w-0">
                  <span
                    className="w-2.5 h-2.5 rounded-full shrink-0"
                    style={{ backgroundColor: item.color }}
                  />
                  <span className={`truncate font-medium ${isHovered ? 'text-white' : 'text-zinc-300'}`}>
                    {item.category}
                  </span>
                </div>
                <div className="flex items-center gap-2.5 font-mono tabular-nums shrink-0">
                  <span className="text-zinc-400">{formatCurrency(item.currentValue, false, currency, locale)}</span>
                  <span className="text-zinc-100 font-bold w-12 text-right">
                    {formatPercent(item.sharePct, false, 2, locale)}
                  </span>
                </div>
              </div>

                            <div className="w-full h-1 bg-zinc-800/60 rounded-full overflow-hidden">
                <div
                  className="h-full rounded-full transition-all duration-300"
                  style={{
                    width: `${Math.min(100, Math.max(2, item.sharePct))}%`,
                    backgroundColor: item.color,
                  }}
                />
              </div>
            </button>
          );
        })}
      </div>
    </div>
  );
};
