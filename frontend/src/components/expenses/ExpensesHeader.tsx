import React from 'react';
import { useTranslation } from 'react-i18next';
import {
  ChevronDown,
  Download,
  Loader2,
  PieChart,
  Receipt,
  RefreshCw,
  SlidersHorizontal,
  Sparkles,
  TableProperties,
  Upload,
} from 'lucide-react';
import type { ExpenseViewMode } from '../../types/expense.types.ts';

const VIEW_MODES: ExpenseViewMode[] = ['ANNUAL', 'MONTH_DETAIL', 'CUSTOM'];

const VIEW_MODE_ICONS = {
  ANNUAL: TableProperties,
  MONTH_DETAIL: PieChart,
  CUSTOM: SlidersHorizontal,
} as const;

interface ExpensesHeaderProps {
  hasAnyData: boolean;
  activeYear: number;
  availableYears: number[];
  onSwitchYear: (year: number) => void;
  viewMode: ExpenseViewMode;
  onSwitchViewMode: (mode: ExpenseViewMode) => void;
  reclassifying: boolean;
  onReclassify: () => void;
  canExport: boolean;
  onExport: () => void;
  isRefreshing: boolean;
  onReload: () => void;
  onImport: () => void;
}

export const ExpensesHeader: React.FC<ExpensesHeaderProps> = ({
  hasAnyData,
  activeYear,
  availableYears,
  onSwitchYear,
  viewMode,
  onSwitchViewMode,
  reclassifying,
  onReclassify,
  canExport,
  onExport,
  isRefreshing,
  onReload,
  onImport,
}) => {
  const { t } = useTranslation();

  return (
    <div className="flex flex-col xl:flex-row xl:items-center justify-between gap-4 pb-4 border-b border-zinc-800/80">
      <div>
        <div className="flex items-center gap-2 text-xs text-zinc-400 mb-1">
          <Receipt className="w-4 h-4 text-emerald-400" />
          <span>{t('expenses.badge')}</span>
        </div>
        <h1 className="text-xl sm:text-2xl font-bold text-zinc-100 tracking-tight">
          {t('expenses.title')}
        </h1>
        <p className="text-xs sm:text-sm text-zinc-400 mt-0.5 max-w-3xl">{t('expenses.subtitle')}</p>
      </div>

      <div className="flex flex-wrap items-center gap-2 shrink-0">
        {hasAnyData && (
          <>
            <div className="relative">
              <select
                value={activeYear}
                onChange={(e) => onSwitchYear(Number(e.target.value))}
                aria-label={t('expenses.selectYearAria')}
                className="appearance-none bg-zinc-900 border border-zinc-700/80 text-zinc-200 text-xs sm:text-sm font-semibold rounded-lg pl-3 pr-8 py-2 cursor-pointer hover:border-zinc-500 focus:outline-none focus:ring-1 focus:ring-emerald-500"
              >
                {availableYears.map((y) => (
                  <option key={y} value={y}>
                    {t('expenses.yearLabel', { year: y })}
                  </option>
                ))}
              </select>
              <ChevronDown className="w-4 h-4 text-zinc-400 absolute right-2.5 top-1/2 -translate-y-1/2 pointer-events-none" />
            </div>

            <div className="inline-flex rounded-lg bg-zinc-900/90 p-1 border border-zinc-800 text-xs font-medium">
              {VIEW_MODES.map((mode) => {
                const Icon = VIEW_MODE_ICONS[mode];
                return (
                  <button
                    type="button"
                    key={mode}
                    aria-pressed={viewMode === mode}
                    onClick={() => onSwitchViewMode(mode)}
                    className={`flex items-center gap-1.5 px-3 py-1.5 rounded-md transition cursor-pointer ${
                      viewMode === mode
                        ? 'bg-zinc-800 text-emerald-400 shadow-sm font-semibold'
                        : 'text-zinc-400 hover:text-zinc-200'
                    }`}
                  >
                    <Icon className="w-3.5 h-3.5" />
                    <span>{t(`expenses.viewModes.${mode}`)}</span>
                  </button>
                );
              })}
            </div>

            <button
              type="button"
              disabled={reclassifying}
              onClick={onReclassify}
              className="inline-flex items-center gap-1.5 px-3 py-2 rounded-lg bg-zinc-900 hover:bg-zinc-800 border border-zinc-700/80 text-zinc-200 text-xs font-semibold transition disabled:opacity-50 cursor-pointer"
            >
              {reclassifying ? (
                <Loader2 className="w-3.5 h-3.5 text-emerald-400 animate-spin" />
              ) : (
                <Sparkles className="w-3.5 h-3.5 text-emerald-400" />
              )}
              <span>{reclassifying ? t('expenses.reclassifying') : t('expenses.reclassifyAction')}</span>
            </button>

            <button
              type="button"
              disabled={!canExport}
              onClick={onExport}
              className="inline-flex items-center gap-1.5 px-3 py-2 rounded-lg bg-zinc-900 hover:bg-zinc-800 border border-zinc-700/80 text-zinc-200 text-xs font-semibold transition disabled:opacity-40 cursor-pointer"
            >
              <Download className="w-3.5 h-3.5 text-zinc-400" />
              <span>{t('expenses.exportCsv')}</span>
            </button>
          </>
        )}

        <button
          type="button"
          onClick={onReload}
          aria-label={t('dashboard.refreshTitle')}
          title={t('dashboard.refreshTitle')}
          className="p-2 rounded-lg bg-zinc-900 border border-zinc-800 text-zinc-400 hover:text-zinc-200 hover:border-zinc-700 transition cursor-pointer"
        >
          <RefreshCw className={`w-4 h-4 ${isRefreshing ? 'animate-spin' : ''}`} />
        </button>

        <button
          type="button"
          onClick={onImport}
          className="inline-flex items-center gap-2 px-4 py-2 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white text-xs sm:text-sm font-semibold shadow-sm transition cursor-pointer"
        >
          <Upload className="w-4 h-4" />
          <span>{t('expenses.importButton')}</span>
        </button>
      </div>
    </div>
  );
};
