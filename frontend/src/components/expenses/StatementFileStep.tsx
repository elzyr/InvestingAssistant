import React, { useId, useRef } from 'react';
import { useTranslation } from 'react-i18next';
import { Loader2, Sparkles, Upload } from 'lucide-react';
import type { BankProfile, ExpenseStatusResponse } from '../../types/expense.types.ts';

const DEFAULT_PROFILES: BankProfile[] = [
  'AUTO',
  'MBANK',
  'REVOLUT',
  'WISE',
  'PKO_BP',
  'ING',
  'SANTANDER',
  'PEKAO',
  'GENERIC',
];

const FIELD_CLASS =
  'w-full bg-zinc-950 border border-zinc-800 text-zinc-100 rounded-lg px-3 py-2 focus:outline-none focus:border-emerald-500';

interface StatementFileStepProps {
  file: File | null;
  onFileSelected: (file: File | null) => void;
  bankProfile: BankProfile;
  onBankProfileChange: (profile: BankProfile) => void;
  accountLabel: string;
  onAccountLabelChange: (label: string) => void;
  useAi: boolean;
  onUseAiChange: (value: boolean) => void;
  status: ExpenseStatusResponse | null;
  loading: boolean;
  onSubmit: (e: React.FormEvent) => void;
  onCancel: () => void;
}

export const StatementFileStep: React.FC<StatementFileStepProps> = ({
  file,
  onFileSelected,
  bankProfile,
  onBankProfileChange,
  accountLabel,
  onAccountLabelChange,
  useAi,
  onUseAiChange,
  status,
  loading,
  onSubmit,
  onCancel,
}) => {
  const { t } = useTranslation();
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const profileId = useId();
  const labelId = useId();
  const bankProfiles = status?.supportedBankProfiles?.length
    ? status.supportedBankProfiles
    : DEFAULT_PROFILES;

  const openFilePicker = () => fileInputRef.current?.click();

  return (
    <form onSubmit={onSubmit} className="space-y-4 text-xs">
      <div
        role="button"
        tabIndex={0}
        aria-label={t('expenses.upload.dropLabel')}
        onDragOver={(e) => e.preventDefault()}
        onDrop={(e) => {
          e.preventDefault();
          const dropped = e.dataTransfer.files?.[0] ?? null;
          if (dropped) onFileSelected(dropped);
        }}
        onClick={openFilePicker}
        onKeyDown={(e) => {
          if (e.key === 'Enter' || e.key === ' ') {
            e.preventDefault();
            openFilePicker();
          }
        }}
        className="border-2 border-dashed border-zinc-700/80 hover:border-emerald-500/60 focus-visible:border-emerald-500/60 focus:outline-none bg-zinc-950/60 rounded-xl p-6 text-center cursor-pointer transition space-y-2"
      >
        <Upload className="w-7 h-7 text-emerald-400 mx-auto" />
        <p className="text-zinc-200 font-medium">{file ? file.name : t('expenses.upload.dropLabel')}</p>
        {file && <p className="text-[11px] font-mono text-zinc-500">{(file.size / 1024).toFixed(1)} KB</p>}
        <input
          ref={fileInputRef}
          type="file"
          accept=".pdf,.csv"
          tabIndex={-1}
          aria-hidden="true"
          onChange={(e) => {
            onFileSelected(e.target.files?.[0] ?? null);
            e.target.value = '';
          }}
          className="hidden"
        />
      </div>

      <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
        <div className="space-y-1.5">
          <label htmlFor={profileId} className="block text-zinc-300 font-medium">
            {t('expenses.upload.bankProfile')}
          </label>
          <select
            id={profileId}
            value={bankProfile}
            onChange={(e) => onBankProfileChange(e.target.value as BankProfile)}
            className={FIELD_CLASS}
          >
            {bankProfiles.map((bp) => (
              <option key={bp} value={bp}>
                {bp}
              </option>
            ))}
          </select>
        </div>

        <div className="space-y-1.5">
          <label htmlFor={labelId} className="block text-zinc-300 font-medium">
            {t('expenses.upload.accountLabel')}
          </label>
          <input
            id={labelId}
            type="text"
            maxLength={120}
            value={accountLabel}
            onChange={(e) => onAccountLabelChange(e.target.value)}
            placeholder={t('expenses.upload.accountPlaceholder')}
            className={FIELD_CLASS}
          />
        </div>
      </div>

      {status?.aiEnabled ? (
        <label className="flex items-center gap-2 text-zinc-300 bg-emerald-950/25 border border-emerald-800/40 rounded-lg p-3 cursor-pointer">
          <input
            type="checkbox"
            checked={useAi}
            onChange={(e) => onUseAiChange(e.target.checked)}
            className="accent-emerald-500"
          />
          <Sparkles className="w-4 h-4 text-emerald-400 shrink-0" />
          <span>{t('expenses.upload.useAiLabel', { model: status.aiModel || 'tev1:4b' })}</span>
        </label>
      ) : (
        <p className="text-[11px] text-zinc-500 bg-zinc-950/50 border border-zinc-800/60 rounded-lg p-2.5">
          {t('expenses.upload.aiDisabledHint')}
        </p>
      )}

      <div className="flex items-center justify-end gap-2 pt-3 border-t border-zinc-800">
        <button
          type="button"
          onClick={onCancel}
          className="px-3.5 py-2 rounded-lg bg-zinc-800 hover:bg-zinc-700 text-zinc-300 font-medium transition cursor-pointer"
        >
          {t('common.cancel')}
        </button>
        <button
          type="submit"
          disabled={!file || loading}
          className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white font-semibold transition disabled:opacity-50 cursor-pointer"
        >
          {loading && <Loader2 className="w-3.5 h-3.5 animate-spin" />}
          <span>{loading ? t('expenses.upload.parsing') : t('expenses.upload.previewAction')}</span>
        </button>
      </div>
    </form>
  );
};
