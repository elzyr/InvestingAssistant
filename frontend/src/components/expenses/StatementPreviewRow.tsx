import React from 'react';
import { useTranslation } from 'react-i18next';
import type { ExpenseCategory, PreviewTransactionItem } from '../../types/expense.types.ts';
import type { RowOverride } from '../../utils/buildCommitStatementPayload.ts';
import {
  formatExpenseCurrency,
  getCategoryMeta,
  getSelectableCategoriesForAmount,
  shouldAutoRememberRule,
} from '../../utils/expenseFormatters.ts';

interface StatementPreviewRowProps {
  row: PreviewTransactionItem;
  override?: RowOverride;
  locale: string;
  onOverrideChange: (id: string, patch: Partial<RowOverride>) => void;
}

export const StatementPreviewRow: React.FC<StatementPreviewRowProps> = ({
  row,
  override,
  locale,
  onOverrideChange,
}) => {
  const { t } = useTranslation();

  return (
    <div
      className={`p-3 flex flex-col sm:flex-row sm:items-center justify-between gap-2 ${
        row.duplicate ? 'opacity-60 bg-zinc-950/40' : 'bg-zinc-900/30'
      }`}
    >
      <div className="min-w-0 flex-1">
        <div className="flex items-center gap-2">
          <span className="font-mono text-zinc-500">{row.txDate}</span>
          <span className="font-semibold text-zinc-200 truncate">{row.merchantDisplay}</span>
          <span className="text-[10px] font-mono px-1.5 py-0.5 rounded bg-zinc-800 text-zinc-400">
            {row.classificationSource}
          </span>
        </div>
        <p className="text-[11px] text-zinc-500 truncate mt-0.5" title={row.rawDescription}>
          {row.rawDescription}
        </p>
      </div>

      <div className="flex flex-wrap items-center gap-2 shrink-0">
        <span
          className={`font-mono font-semibold tabular-nums ${
            row.baseAmount > 0 ? 'text-emerald-400' : 'text-zinc-100'
          }`}
        >
          {formatExpenseCurrency(row.baseAmount, true, row.baseCurrency, locale)}
        </span>

        {!row.duplicate && override && (
          <>
            <select
              value={override.category}
              aria-label={`${t('expenses.table.colCategory')}: ${row.merchantDisplay}`}
              onChange={(e) => {
                const nextCat = e.target.value as ExpenseCategory;
                onOverrideChange(row.id, {
                  category: nextCat,
                  rememberRule: shouldAutoRememberRule(nextCat, row.category, row.amount),
                });
              }}
              className="bg-zinc-950 border border-zinc-700 text-zinc-100 rounded px-2 py-1 text-xs focus:outline-none focus:border-emerald-500"
            >
              {getSelectableCategoriesForAmount(row.amount).map((cat) => (
                <option key={cat} value={cat}>
                  {t(getCategoryMeta(cat).labelKey)}
                </option>
              ))}
            </select>

            <label className="inline-flex items-center gap-1 text-[11px] text-zinc-300 cursor-pointer">
              <input
                type="checkbox"
                checked={override.rememberRule}
                onChange={(e) => onOverrideChange(row.id, { rememberRule: e.target.checked })}
                className="accent-emerald-500"
              />
              <span>{t('expenses.upload.rememberRule')}</span>
            </label>

            <label className="inline-flex items-center gap-1 text-[11px] text-zinc-400 cursor-pointer">
              <input
                type="checkbox"
                checked={override.excluded}
                onChange={(e) => onOverrideChange(row.id, { excluded: e.target.checked })}
                className="accent-rose-500"
              />
              <span>{t('expenses.upload.excludeRow')}</span>
            </label>
          </>
        )}
      </div>
    </div>
  );
};
