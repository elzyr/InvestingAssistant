import React, { useState } from 'react';
import { useTranslation } from 'react-i18next';
import type { MonthlyCategoryBreakdown } from '../../types/reports.types.ts';
import { formatCurrency, formatPercent, toLocale } from '../../utils/format.ts';
import { Card } from '../common/Card.tsx';
import { StatusCard } from '../common/StatusCard.tsx';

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
    return <StatusCard title={t('reports.noStructureData')} />;
  }

  const activeItem = breakdown.find((item) => item.category === hovered);

  return (
    <Card className="p-4 sm:p-5 flex flex-col justify-between gap-4">
      <div className="space-y-4">
        <div className="flex items-start justify-between gap-3">
          <div className="min-w-0">
            <h3 className="text-sm font-semibold text-white">{t('reports.structureTitle')}</h3>
            <p className="text-xs text-slate-400 mt-0.5">{t('reports.structureSubtitle')}</p>
          </div>
          <div className="text-right font-mono shrink-0">
            <span className="text-xs text-slate-400 block">{t('reports.total')}</span>
            <span className="text-sm font-semibold text-white tabular-nums">
              {formatCurrency(totalValue, false, currency, locale)}
            </span>
          </div>
        </div>

        <div className="space-y-2">
          <div className="h-3.5 w-full bg-chrome rounded-md overflow-hidden flex p-0.5 gap-0.5 border border-slate-800">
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
                  className={`h-full rounded-sm transition-opacity duration-150 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-white ${
                    hovered && !isHovered ? 'opacity-50' : 'opacity-100'
                  }`}
                />
              );
            })}
          </div>

          <div className="min-h-5 flex flex-wrap items-center justify-between gap-2 text-xs font-mono">
            {activeItem ? (
              <>
                <span className="text-white font-medium">{activeItem.category}</span>
                <span className="text-emerald-400 font-semibold">
                  {formatPercent(activeItem.sharePct, false, 2, locale)} · {formatCurrency(activeItem.currentValue, false, currency, locale)}
                </span>
              </>
            ) : (
              <>
                <span className="text-slate-400 font-sans">{t('reports.hoverSegment')}</span>
                <span className="text-slate-400">{t('reports.totalAllocation')}</span>
              </>
            )}
          </div>
        </div>
      </div>

      <div className="border-t border-slate-800/90 pt-1 grid grid-cols-1 md:grid-cols-2 2xl:grid-cols-1 gap-x-6">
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
              className={`w-full text-left py-2.5 px-2 rounded-lg border-b border-slate-800/70 transition-colors duration-150 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 ${
                isHovered ? 'bg-elevated/60' : 'hover:bg-elevated/35'
              }`}
            >
              <div className="flex flex-wrap items-center justify-between gap-x-3 gap-y-1 text-xs mb-1.5">
                <div className="flex items-center gap-2 min-w-0">
                  <span
                    className="w-2.5 h-2.5 rounded-full shrink-0"
                    style={{ backgroundColor: item.color }}
                  />
                  <span className={`font-medium ${isHovered ? 'text-white' : 'text-slate-200'}`}>
                    {item.category}
                  </span>
                </div>
                <div className="flex items-center gap-2 font-mono tabular-nums shrink-0">
                  <span className="text-slate-400">{formatCurrency(item.currentValue, false, currency, locale)}</span>
                  <span className="text-white font-semibold">
                    {formatPercent(item.sharePct, false, 2, locale)}
                  </span>
                </div>
              </div>

              <div className="w-full h-1 bg-chrome rounded-full overflow-hidden">
                <div
                  className="h-full rounded-full"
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
    </Card>
  );
};
