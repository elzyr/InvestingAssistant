import React from 'react';
import { Card } from '../common/Card.tsx';

interface MonthRibbonItem {
  id: number | string;
  shortName: string;
  hasData: boolean;
  positive: boolean;
  label: string;
}

interface MonthRibbonProps {
  items: MonthRibbonItem[];
  selectedId: number | string | null;
  onSelect: (id: number | string) => void;
}

export const MonthRibbon: React.FC<MonthRibbonProps> = ({ items, selectedId, onSelect }) => (
  <Card className="p-3">
    <div className="grid grid-cols-4 sm:grid-cols-6 xl:grid-cols-12 gap-1.5">
      {items.map((item) => {
        const isSelected = selectedId === item.id;
        return (
          <button
            type="button"
            key={item.id}
            aria-pressed={isSelected}
            onClick={() => onSelect(item.id)}
            className={`py-2 px-1.5 rounded-lg text-xs font-mono transition-colors duration-150 flex flex-col items-center justify-center gap-1 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 ${
              isSelected
                ? 'bg-elevated border border-emerald-500/50 text-white font-semibold'
                : item.hasData
                ? 'bg-chrome/60 hover:bg-elevated/70 text-slate-200 hover:text-white border border-slate-800/80'
                : 'bg-chrome/30 text-slate-500 hover:text-slate-300 border border-slate-800/50'
            }`}
          >
            <span className="font-sans font-medium text-xs">{item.shortName}</span>
            <div className="flex items-center gap-1 min-w-0">
              <span
                className={`w-1.5 h-1.5 rounded-full shrink-0 ${
                  !item.hasData ? 'bg-slate-600' : item.positive ? 'bg-emerald-400' : 'bg-rose-400'
                }`}
              />
              <span
                className={`text-[11px] truncate ${
                  !item.hasData
                    ? 'text-slate-500'
                    : item.positive
                    ? 'text-emerald-400'
                    : 'text-rose-400'
                }`}
              >
                {item.hasData ? item.label : '—'}
              </span>
            </div>
          </button>
        );
      })}
    </div>
  </Card>
);
