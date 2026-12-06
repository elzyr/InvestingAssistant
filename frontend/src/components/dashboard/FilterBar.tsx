import { useTranslation } from 'react-i18next';
import { Search } from 'lucide-react';
import type { AssetFilterType, SortOption } from '../../types/dashboard.ts';
import { Select } from '../common/FormFields.tsx';

const FILTERS: { id: AssetFilterType; labelKey: string }[] = [
  { id: 'ALL', labelKey: 'dashboard.filterAll' },
  { id: 'ETF', labelKey: 'dashboard.filterEtf' },
  { id: 'BOND', labelKey: 'dashboard.filterBond' },
  { id: 'STOCK', labelKey: 'dashboard.filterStock' },
];

interface FilterBarProps {
  searchQuery: string;
  onSearchChange: (query: string) => void;
  activeFilter: AssetFilterType;
  onFilterChange: (filter: AssetFilterType) => void;
  sortBy: SortOption;
  onSortChange: (sort: SortOption) => void;
}

export const FilterBar = ({
  searchQuery,
  onSearchChange,
  activeFilter,
  onFilterChange,
  sortBy,
  onSortChange,
}: FilterBarProps) => {
  const { t } = useTranslation();

  return (
    <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2.5 pt-1">
      <div className="flex flex-wrap items-center gap-2">
        <div className="relative w-full sm:w-48">
          <Search className="w-3.5 h-3.5 text-zinc-400 absolute left-2.5 top-1/2 -translate-y-1/2 pointer-events-none" />
          <input
            type="text"
            value={searchQuery}
            onChange={(e) => onSearchChange(e.target.value)}
            aria-label={t('dashboard.searchPlaceholder')}
            placeholder={t('dashboard.searchPlaceholder')}
            className="bg-card border border-zinc-800 rounded-lg pl-8 pr-3 py-1.5 text-xs text-zinc-200 placeholder:text-zinc-400 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/75 focus-visible:border-emerald-400 w-full transition"
          />
        </div>

        <div className="flex flex-wrap items-center gap-1.5 text-xs font-mono">
          {FILTERS.map(({ id, labelKey }) => {
            const isActive = activeFilter === id;
            return (
              <button
                key={id}
                type="button"
                aria-pressed={isActive}
                onClick={() => onFilterChange(id)}
                className={`px-3 py-1.5 rounded-lg border transition cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 ${
                  isActive
                    ? 'bg-emerald-400 text-zinc-950 font-bold border-emerald-400 shadow-sm shadow-emerald-500/20'
                    : 'bg-card text-zinc-300 hover:text-white border-zinc-800'
                }`}
              >
                {t(labelKey)}
              </button>
            );
          })}
        </div>
      </div>

      <div className="flex items-center gap-1.5 text-xs text-zinc-300 self-start sm:self-auto">
        <Select
          variant="compact"
          value={sortBy}
          onChange={(e) => onSortChange(e.target.value as SortOption)}
          aria-label={t('dashboard.sortAria')}
          className="bg-card border-zinc-800 hover:border-zinc-700 py-1.5 text-xs text-zinc-200 w-auto"
        >
          <option value="value" className="bg-zinc-900">{t('dashboard.sortByValue')}</option>
          <option value="profit" className="bg-zinc-900">{t('dashboard.sortByProfit')}</option>
          <option value="share" className="bg-zinc-900">{t('dashboard.sortByShare')}</option>
          <option value="name" className="bg-zinc-900">{t('dashboard.sortByName')}</option>
          <option value="xirr" className="bg-zinc-900">{t('dashboard.sortByXirr')}</option>
        </Select>
      </div>
    </div>
  );
};
