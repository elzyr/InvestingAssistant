import React, { useMemo, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { AlertTriangle, ArrowLeft, CheckCircle2, HelpCircle, Loader2 } from 'lucide-react';
import type { StatementPreviewResponse } from '../../types/expense.types.ts';
import type { RowOverride } from '../../utils/buildCommitStatementPayload.ts';
import {
  formatExpenseCurrency,
  groupPreviewRows,
  groupPreviewRowsByMonth,
} from '../../utils/expenseFormatters.ts';
import { StatementPreviewRow } from './StatementPreviewRow.tsx';

type PreviewTab = 'REVIEW' | 'READY' | 'DUPLICATES';

const PAGE_SIZE = 100;

const TAB_ACTIVE_CLASS: Record<PreviewTab, string> = {
  REVIEW: 'bg-zinc-800 text-amber-300 font-semibold',
  READY: 'bg-zinc-800 text-emerald-400 font-semibold',
  DUPLICATES: 'bg-zinc-800 text-zinc-200 font-semibold',
};

interface StatementPreviewStepProps {
  preview: StatementPreviewResponse;
  overrides: Record<string, RowOverride>;
  onOverrideChange: (id: string, patch: Partial<RowOverride>) => void;
  locale: string;
  committing: boolean;
  onBack: () => void;
  onCommit: () => void;
}

export const StatementPreviewStep: React.FC<StatementPreviewStepProps> = ({
  preview,
  overrides,
  onOverrideChange,
  locale,
  committing,
  onBack,
  onCommit,
}) => {
  const { t } = useTranslation();
  const monthBreakdown = useMemo(() => groupPreviewRowsByMonth(preview.transactions), [preview]);
  const allGrouped = useMemo(() => groupPreviewRows(preview.transactions), [preview]);

  const [selectedMonth, setSelectedMonth] = useState('ALL');
  const [visibleLimit, setVisibleLimit] = useState(PAGE_SIZE);
  const [tab, setTab] = useState<PreviewTab>(
    allGrouped.needsReview.length > 0 ? 'REVIEW' : allGrouped.ready.length > 0 ? 'READY' : 'DUPLICATES'
  );

  const grouped = useMemo(
    () =>
      selectedMonth === 'ALL'
        ? allGrouped
        : groupPreviewRows(preview.transactions.filter((tx) => tx.txDate.startsWith(selectedMonth))),
    [preview, selectedMonth, allGrouped]
  );

  const newRowsCount = allGrouped.needsReview.length + allGrouped.ready.length;
  const activeRows =
    tab === 'REVIEW' ? grouped.needsReview : tab === 'READY' ? grouped.ready : grouped.duplicates;
  const visibleRows = activeRows.slice(0, visibleLimit);
  const remainingRowsCount = Math.max(0, activeRows.length - visibleRows.length);

  const selectMonth = (month: string) => {
    setSelectedMonth(month);
    setVisibleLimit(PAGE_SIZE);
  };
  const selectTab = (next: PreviewTab) => {
    setTab(next);
    setVisibleLimit(PAGE_SIZE);
  };

  const tabs: { id: PreviewTab; label: string }[] = [
    { id: 'REVIEW', label: t('expenses.upload.tabNeedsReview', { count: grouped.needsReview.length }) },
    { id: 'READY', label: t('expenses.upload.tabReady', { count: grouped.ready.length }) },
    { id: 'DUPLICATES', label: t('expenses.upload.tabDuplicates', { count: grouped.duplicates.length }) },
  ];

  return (
    <div className="space-y-4 text-xs">
      <div className="flex flex-wrap items-center justify-between gap-2 p-3 rounded-xl bg-zinc-950/70 border border-zinc-800">
        <div className="flex flex-wrap items-center gap-2">
          <span className="font-semibold text-zinc-100">{preview.fileName}</span>
          <span className="px-2 py-0.5 rounded bg-zinc-800 font-mono text-[11px] text-zinc-300">
            {preview.detectedBankProfile}
          </span>
          <span className="px-2 py-0.5 rounded bg-zinc-800 font-mono text-[11px] text-zinc-300">
            {preview.currency}
          </span>
          {preview.periodStart && preview.periodEnd && (
            <span className="font-mono text-[11px] text-zinc-400">
              {preview.periodStart} → {preview.periodEnd}
            </span>
          )}
        </div>

        <div>
          {preview.reconciliation.status === 'VERIFIED' ? (
            <span className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-emerald-950/50 border border-emerald-700/50 text-emerald-300 font-mono">
              <CheckCircle2 className="w-3.5 h-3.5" />
              {t('expenses.upload.reconciledVerified')}
            </span>
          ) : preview.reconciliation.status === 'MISMATCH' ? (
            <span className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-rose-950/50 border border-rose-700/50 text-rose-300 font-mono">
              <AlertTriangle className="w-3.5 h-3.5" />
              {t('expenses.upload.reconciledMismatch', {
                delta: formatExpenseCurrency(
                  preview.reconciliation.discrepancy ?? 0,
                  true,
                  preview.currency,
                  locale
                ),
              })}
            </span>
          ) : (
            <span className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-zinc-900 border border-zinc-700 text-zinc-400 font-mono">
              <HelpCircle className="w-3.5 h-3.5" />
              {t('expenses.upload.reconciledUnavailable')}
            </span>
          )}
        </div>
      </div>

      {preview.alreadyUploadedFile && (
        <div className="p-2.5 rounded-lg bg-amber-950/40 border border-amber-700/50 text-amber-200 flex items-center gap-2">
          <AlertTriangle className="w-4 h-4 text-amber-400 shrink-0" />
          <span>{t('expenses.upload.alreadyUploaded')}</span>
        </div>
      )}

      {preview.aiWarning && (
        <div className="p-2.5 rounded-lg bg-amber-950/30 border border-amber-800/50 text-amber-200">
          {preview.aiWarning}
        </div>
      )}

      {monthBreakdown.length > 1 && (
        <div className="flex flex-wrap items-center gap-1.5 p-2.5 rounded-lg bg-zinc-950/70 border border-zinc-800">
          <span className="text-[11px] font-semibold text-zinc-400 mr-1">
            {t('expenses.upload.monthsInFile')}:
          </span>
          <button
            type="button"
            aria-pressed={selectedMonth === 'ALL'}
            onClick={() => selectMonth('ALL')}
            className={`px-2.5 py-1 rounded-md text-[11px] font-mono transition cursor-pointer ${
              selectedMonth === 'ALL'
                ? 'bg-emerald-500/20 text-emerald-300 border border-emerald-500/40 font-semibold'
                : 'bg-zinc-900 text-zinc-400 hover:text-zinc-200 border border-zinc-800'
            }`}
          >
            {t('expenses.upload.allMonths', { count: preview.transactions.length })}
          </button>
          {monthBreakdown.map((m) => (
            <button
              type="button"
              key={m.month}
              aria-pressed={selectedMonth === m.month}
              onClick={() => selectMonth(m.month)}
              title={`-${formatExpenseCurrency(m.totalOutflow, false, preview.currency, locale)} / +${formatExpenseCurrency(m.totalInflow, false, preview.currency, locale)}`}
              className={`px-2.5 py-1 rounded-md text-[11px] font-mono transition cursor-pointer ${
                selectedMonth === m.month
                  ? 'bg-emerald-500/20 text-emerald-300 border border-emerald-500/40 font-semibold'
                  : 'bg-zinc-900 text-zinc-300 hover:bg-zinc-800 border border-zinc-800'
              }`}
            >
              {m.month} ({m.count})
            </button>
          ))}
        </div>
      )}

      <div className="inline-flex rounded-lg bg-zinc-950 p-1 border border-zinc-800 font-medium">
        {tabs.map(({ id, label }) => (
          <button
            type="button"
            key={id}
            aria-pressed={tab === id}
            onClick={() => selectTab(id)}
            className={`px-3 py-1.5 rounded-md transition cursor-pointer ${
              tab === id ? TAB_ACTIVE_CLASS[id] : 'text-zinc-400 hover:text-zinc-200'
            }`}
          >
            {label}
          </button>
        ))}
      </div>

      <div className="max-h-80 overflow-y-auto border border-zinc-800 rounded-lg divide-y divide-zinc-800/60">
        {visibleRows.length === 0 ? (
          <div className="py-8 text-center text-zinc-500">{t('expenses.upload.noRowsInTab')}</div>
        ) : (
          visibleRows.map((row) => (
            <StatementPreviewRow
              key={row.id}
              row={row}
              override={overrides[row.id]}
              locale={locale}
              onOverrideChange={onOverrideChange}
            />
          ))
        )}
        {remainingRowsCount > 0 && (
          <div className="p-2.5 text-center bg-zinc-950/60">
            <button
              type="button"
              onClick={() => setVisibleLimit((n) => n + PAGE_SIZE)}
              className="px-3 py-1.5 rounded-lg bg-zinc-800 hover:bg-zinc-700 text-xs font-medium text-zinc-200 transition cursor-pointer"
            >
              {t('expenses.table.showMore', { remaining: remainingRowsCount })}
            </button>
          </div>
        )}
      </div>

      <div className="flex items-center justify-between gap-2 pt-3 border-t border-zinc-800">
        <button
          type="button"
          onClick={onBack}
          className="inline-flex items-center gap-1.5 px-3 py-2 rounded-lg bg-zinc-800 hover:bg-zinc-700 text-zinc-300 font-medium transition cursor-pointer"
        >
          <ArrowLeft className="w-3.5 h-3.5" />
          <span>{t('expenses.upload.backToFile')}</span>
        </button>

        <button
          type="button"
          disabled={committing}
          onClick={onCommit}
          className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white font-semibold transition disabled:opacity-50 cursor-pointer"
        >
          {committing && <Loader2 className="w-3.5 h-3.5 animate-spin" />}
          <span>
            {committing
              ? t('expenses.upload.committing')
              : t('expenses.upload.commitAction', { count: newRowsCount })}
          </span>
        </button>
      </div>
    </div>
  );
};
