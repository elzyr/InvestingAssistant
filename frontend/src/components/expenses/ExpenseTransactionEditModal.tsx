import React, { useId, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { Loader2 } from 'lucide-react';
import type {
  ExpenseCategory,
  ExpenseTransactionResponse,
  UpdateExpenseTransactionRequest,
} from '../../types/expense.types.ts';
import {
  getCategoryMeta,
  getSelectableCategoriesForAmount,
  isFlowCompatibleWithAmount,
  resolveCategoryFlowKind,
  shouldAutoRememberRule,
} from '../../utils/expenseFormatters.ts';
import { getApiErrorMessage } from '../../api/baseApi.ts';
import { ErrorBanner } from '../common/ErrorBanner.tsx';
import { Modal } from '../common/Modal.tsx';

interface ExpenseTransactionEditModalProps {
  transaction: ExpenseTransactionResponse | null;
  onClose: () => void;
  onSave: (txId: string, payload: UpdateExpenseTransactionRequest) => Promise<void>;
}

const FIELD_CLASS =
  'w-full bg-zinc-950 border border-zinc-800 text-zinc-100 rounded-lg px-3 py-2 focus:outline-none focus:border-emerald-500';

interface EditFormProps {
  transaction: ExpenseTransactionResponse;
  onClose: () => void;
  onSave: ExpenseTransactionEditModalProps['onSave'];
}

const EditForm: React.FC<EditFormProps> = ({ transaction, onClose, onSave }) => {
  const { t } = useTranslation();
  const categoryId = useId();
  const noteId = useId();
  const selectable = getSelectableCategoriesForAmount(transaction.amount);

  const [category, setCategory] = useState<ExpenseCategory>(
    selectable.includes(transaction.category)
      ? transaction.category
      : (selectable[0] ?? 'OTHER_EXPENSE')
  );
  const [excluded, setExcluded] = useState(transaction.excluded);
  const [note, setNote] = useState(transaction.userNote ?? '');
  const [rememberRule, setRememberRule] = useState(false);
  const [applyMatching, setApplyMatching] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleSave = async (e: React.FormEvent) => {
    e.preventDefault();
    setSaving(true);
    setError(null);
    try {
      const flowKind =
        category === transaction.category &&
        isFlowCompatibleWithAmount(transaction.flowKind, transaction.amount)
          ? transaction.flowKind
          : resolveCategoryFlowKind(category, transaction.amount);
      await onSave(transaction.id, {
        category,
        flowKind,
        excluded,
        userNote: note.trim(),
        rememberRule,
        applyToMatching: applyMatching,
      });
      onClose();
    } catch (err) {
      setError(getApiErrorMessage(err, 'expenses.errors.updateFailed'));
    } finally {
      setSaving(false);
    }
  };

  return (
    <form onSubmit={handleSave} className="p-5 space-y-4 text-xs">
      <ErrorBanner error={error} />
      <div className="p-2.5 rounded-lg bg-zinc-950 border border-zinc-800 text-zinc-400 break-words">
        {transaction.rawDescription}
      </div>

      <div className="space-y-1.5">
        <label htmlFor={categoryId} className="block text-zinc-300 font-medium">
          {t('expenses.table.categoryLabel')}
        </label>
        <select
          id={categoryId}
          value={category}
          onChange={(e) => {
            const next = e.target.value as ExpenseCategory;
            setCategory(next);
            setRememberRule(shouldAutoRememberRule(next, transaction.category, transaction.amount));
          }}
          className={FIELD_CLASS}
        >
          {selectable.map((cat) => (
            <option key={cat} value={cat}>
              {t(getCategoryMeta(cat).labelKey)}
            </option>
          ))}
        </select>
      </div>

      <div className="space-y-1.5">
        <label htmlFor={noteId} className="block text-zinc-300 font-medium">
          {t('expenses.table.noteLabel')}
        </label>
        <input
          id={noteId}
          type="text"
          maxLength={255}
          value={note}
          onChange={(e) => setNote(e.target.value)}
          placeholder={t('expenses.table.notePlaceholder')}
          className={FIELD_CLASS}
        />
      </div>

      <div className="space-y-2 pt-1">
        <label className="flex items-center gap-2 text-zinc-300 cursor-pointer">
          <input
            type="checkbox"
            checked={excluded}
            onChange={(e) => setExcluded(e.target.checked)}
            className="accent-emerald-500"
          />
          <span>{t('expenses.table.excludedLabel')}</span>
        </label>
        <label className="flex items-center gap-2 text-zinc-300 cursor-pointer">
          <input
            type="checkbox"
            checked={rememberRule}
            onChange={(e) => setRememberRule(e.target.checked)}
            className="accent-emerald-500"
          />
          <span>{t('expenses.table.rememberRuleLabel')}</span>
        </label>
        <label className="flex items-center gap-2 text-zinc-300 cursor-pointer">
          <input
            type="checkbox"
            checked={applyMatching}
            onChange={(e) => setApplyMatching(e.target.checked)}
            className="accent-emerald-500"
          />
          <span>{t('expenses.table.applyMatchingLabel')}</span>
        </label>
      </div>

      <div className="flex items-center justify-end gap-2 pt-3 border-t border-zinc-800">
        <button
          type="button"
          onClick={onClose}
          className="px-3.5 py-2 rounded-lg bg-zinc-800 hover:bg-zinc-700 text-zinc-300 font-medium transition cursor-pointer"
        >
          {t('common.cancel')}
        </button>
        <button
          type="submit"
          disabled={saving}
          className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white font-semibold transition disabled:opacity-60 cursor-pointer"
        >
          {saving && <Loader2 className="w-3.5 h-3.5 animate-spin" />}
          <span>{t('expenses.table.saveChanges')}</span>
        </button>
      </div>
    </form>
  );
};

export const ExpenseTransactionEditModal: React.FC<ExpenseTransactionEditModalProps> = ({
  transaction,
  onClose,
  onSave,
}) => {
  const { t } = useTranslation();

  return (
    <Modal
      isOpen={Boolean(transaction)}
      onClose={onClose}
      title={<span className="text-sm font-semibold text-zinc-100">{t('expenses.table.editTitle')}</span>}
      subtitle={transaction ? `${transaction.txDate} • ${transaction.merchantDisplay}` : undefined}
    >
      {transaction && (
        <EditForm key={transaction.id} transaction={transaction} onClose={onClose} onSave={onSave} />
      )}
    </Modal>
  );
};
