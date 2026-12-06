import React from 'react';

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
  <div className="bg-zinc-900/40 border border-zinc-800/80 rounded-xl p-2.5 sm:p-3 overflow-x-auto">
    <div className="flex items-center gap-1.5 min-w-[640px]">
      {items.map((item) => {
        const isSelected = selectedId === item.id;
        return (
          <button
            type="button"
            key={item.id}
            aria-pressed={isSelected}
            onClick={() => onSelect(item.id)}
            className={`flex-1 py-2 px-2 rounded-lg text-xs font-mono transition flex flex-col items-center justify-center gap-1 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 ${
              isSelected
                ? 'bg-emerald-500/15 border border-emerald-500/40 text-emerald-300 font-bold shadow-sm'
                : item.hasData
                ? 'bg-zinc-800/40 hover:bg-zinc-800/80 text-zinc-300 hover:text-zinc-100 border border-zinc-800/60'
                : 'bg-zinc-900/30 text-zinc-400 hover:text-zinc-200 border border-zinc-800/40'
            }`}
          >
            <span className="font-sans font-semibold tracking-wide text-[11px]">{item.shortName}</span>
            <div className="flex items-center gap-1">
              <span
                className={`w-1.5 h-1.5 rounded-full ${
                  !item.hasData ? 'bg-zinc-600' : item.positive ? 'bg-emerald-400' : 'bg-rose-400'
                }`}
              />
              <span className="text-[10px] text-zinc-400 font-sans truncate max-w-[68px]">
                {item.hasData ? item.label : '—'}
              </span>
            </div>
          </button>
        );
      })}
    </div>
  </div>
);
