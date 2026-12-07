import { useTranslation } from 'react-i18next';
import { Search } from 'lucide-react';
import type { AssetFilterType, SortOption } from '../../types/dashboard.ts';
import { Input, Select } from '../common/FormFields.tsx';
import { SegmentedControl } from '../common/SegmentedControl.tsx';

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
    <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
      <div className="flex flex-wrap items-center gap-2">
        <Input
          variant="compact"
          type="text"
          value={searchQuery}
          onChange={(e) => onSearchChange(e.target.value)}
          aria-label={t('dashboard.searchPlaceholder')}
          placeholder={t('dashboard.searchPlaceholder')}
          wrapperClassName="w-full sm:w-52"
          leadingIcon={
            <Search
              className="w-3.5 h-3.5 text-slate-400 absolute left-2.5 top-1/2 -translate-y-1/2 pointer-events-none"
              strokeWidth={1.6}
            />
          }
          className="bg-card border-slate-700/60"
        />

        <SegmentedControl
          value={activeFilter}
          onChange={onFilterChange}
          tone="emerald"
          size="md"
          className="h-9 items-center"
          options={FILTERS.map(({ id, labelKey }) => ({
            value: id,
            label: t(labelKey),
          }))}
        />
      </div>

      <div className="flex items-center text-xs text-slate-300 self-start sm:self-auto">
        <Select
          variant="compact"
          value={sortBy}
          onChange={(e) => onSortChange(e.target.value as SortOption)}
          aria-label={t('dashboard.sortAria')}
          className="bg-card border-slate-700/60 hover:border-slate-600 text-xs text-slate-200 w-auto"
        >
          <option value="value" className="bg-panel">{t('dashboard.sortByValue')}</option>
          <option value="profit" className="bg-panel">{t('dashboard.sortByProfit')}</option>
          <option value="share" className="bg-panel">{t('dashboard.sortByShare')}</option>
          <option value="name" className="bg-panel">{t('dashboard.sortByName')}</option>
          <option value="xirr" className="bg-panel">{t('dashboard.sortByXirr')}</option>
        </Select>
      </div>
    </div>
  );
};
