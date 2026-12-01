import React from 'react';
import { useTranslation } from 'react-i18next';
import type { ExpensePeriodPreset, StatementSummaryResponse } from '../../types/expense.types.ts';

const PRESETS: ExpensePeriodPreset[] = ['THIS_MONTH', 'LAST_MONTH', 'LAST_3_MONTHS', 'YTD', 'ALL'];

interface ExpenseCustomFilterBarProps {
  preset: ExpensePeriodPreset;
  onSelectPreset: (preset: ExpensePeriodPreset) => void;
  fromDate: string;
  onFromDateChange: (value: string) => void;
  toDate: string;
  onToDateChange: (value: string) => void;
  statements: StatementSummaryResponse[];
  statementId: string;
  onStatementChange: (id: string) => void;
}

const DATE_INPUT_CLASS =
  'bg-zinc-950 border border-zinc-800 text-zinc-200 rounded-lg px-2.5 py-1.5 font-mono focus:outline-none focus:border-emerald-500';

export const ExpenseCustomFilterBar: React.FC<ExpenseCustomFilterBarProps> = ({
  preset,
  onSelectPreset,
  fromDate,
  onFromDateChange,
  toDate,
  onToDateChange,
  statements,
  statementId,
  onStatementChange,
}) => {
  const { t } = useTranslation();

  return (
    <div className="flex flex-wrap items-center justify-between gap-3 bg-zinc-900/40 border border-zinc-800/80 rounded-xl p-3">
      <div className="inline-flex flex-wrap rounded-lg bg-zinc-950 p-1 border border-zinc-800 text-xs font-medium">
        {PRESETS.map((p) => (
          <button
            type="button"
            key={p}
            aria-pressed={preset === p}
            onClick={() => onSelectPreset(p)}
            className={`px-3 py-1.5 rounded-md transition cursor-pointer ${
              preset === p ? 'bg-zinc-800 text-emerald-400 font-semibold' : 'text-zinc-400 hover:text-zinc-200'
            }`}
          >
            {t(`expenses.presets.${p}`)}
          </button>
        ))}
      </div>

      <div className="flex flex-wrap items-center gap-2 text-xs">
        <input
          type="date"
          value={fromDate}
          aria-label={t('expenses.filters.from')}
          onChange={(e) => onFromDateChange(e.target.value)}
          className={DATE_INPUT_CLASS}
        />
        <span className="text-zinc-600">→</span>
        <input
          type="date"
          value={toDate}
          aria-label={t('expenses.filters.to')}
          onChange={(e) => onToDateChange(e.target.value)}
          className={DATE_INPUT_CLASS}
        />

        {statements.length > 0 && (
          <select
            value={statementId}
            aria-label={t('expenses.filters.statement')}
            onChange={(e) => onStatementChange(e.target.value)}
            className="bg-zinc-950 border border-zinc-800 text-zinc-200 rounded-lg px-2.5 py-1.5 focus:outline-none focus:border-emerald-500 max-w-[220px]"
          >
            <option value="">{t('expenses.allStatements')}</option>
            {statements.map((st) => (
              <option key={st.id} value={st.id}>
                {st.fileName} ({st.bankProfile})
              </option>
            ))}
          </select>
        )}
      </div>
    </div>
  );
};
