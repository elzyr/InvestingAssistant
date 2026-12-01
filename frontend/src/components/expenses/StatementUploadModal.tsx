import React, { useEffect, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { FileSpreadsheet } from 'lucide-react';
import type {
  BankProfile,
  ExpenseStatusResponse,
  StatementPreviewResponse,
} from '../../types/expense.types.ts';
import { getApiErrorMessage } from '../../api/baseApi.ts';
import { useCommitStatementMutation, usePreviewStatementMutation } from '../../api/expenseApi.ts';
import { groupPreviewRowsByMonth } from '../../utils/expenseFormatters.ts';
import {
  buildCommitStatementPayload,
  buildInitialOverrides,
  type RowOverride,
} from '../../utils/buildCommitStatementPayload.ts';
import { Modal } from '../common/Modal.tsx';
import { ErrorBanner } from '../common/ErrorBanner.tsx';
import { StatementFileStep } from './StatementFileStep.tsx';
import { StatementPreviewStep } from './StatementPreviewStep.tsx';

interface StatementUploadModalProps {
  isOpen: boolean;
  onClose: () => void;
  status: ExpenseStatusResponse | null;
  onCommitted: (latestMonth?: string) => void;
}

export const StatementUploadModal: React.FC<StatementUploadModalProps> = ({
  isOpen,
  onClose,
  status,
  onCommitted,
}) => {
  const { t, i18n } = useTranslation();
  const locale = i18n.language.startsWith('pl') ? 'pl-PL' : 'en-US';
  const [previewStatement] = usePreviewStatementMutation();
  const [commitStatement] = useCommitStatementMutation();
  const previewRequestRef = useRef<{ abort: () => void } | null>(null);
  const previewGenRef = useRef(0);
  const sessionGenRef = useRef(0);
  const isMountedRef = useRef(true);

  const [file, setFile] = useState<File | null>(null);
  const [bankProfile, setBankProfile] = useState<BankProfile>('AUTO');
  const [accountLabel, setAccountLabel] = useState('');
  const [useAi, setUseAi] = useState(true);
  const [loading, setLoading] = useState(false);
  const [committing, setCommitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [preview, setPreview] = useState<StatementPreviewResponse | null>(null);
  const [overrides, setOverrides] = useState<Record<string, RowOverride>>({});

  useEffect(() => {
    isMountedRef.current = true;
    return () => {
      isMountedRef.current = false;
      previewRequestRef.current?.abort();
    };
  }, []);

  useEffect(() => {
    if (!isOpen) {
      sessionGenRef.current += 1;
    }
  }, [isOpen]);

  const cancelPendingPreview = () => {
    previewRequestRef.current?.abort();
    previewRequestRef.current = null;
    previewGenRef.current += 1;
  };

  const resetAll = () => {
    cancelPendingPreview();
    sessionGenRef.current += 1;
    setFile(null);
    setBankProfile('AUTO');
    setAccountLabel('');
    setUseAi(status?.aiEnabled ?? true);
    setLoading(false);
    setCommitting(false);
    setError(null);
    setPreview(null);
    setOverrides({});
  };

  const handleClose = () => {
    resetAll();
    onClose();
  };

  const handleFileSelected = (selected: File | null) => {
    cancelPendingPreview();
    setLoading(false);
    setFile(selected);
    setPreview(null);
    setOverrides({});
    setError(null);
  };

  const handlePreview = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!file) return;
    cancelPendingPreview();
    const request = previewStatement({
      file,
      bankProfile,
      useAi: status?.aiEnabled ? useAi : false,
      accountLabel,
    });
    previewRequestRef.current = request;
    const gen = previewGenRef.current;

    setLoading(true);
    setError(null);
    try {
      const result = await request.unwrap();
      if (gen !== previewGenRef.current) return;
      setPreview(result);
      setOverrides(buildInitialOverrides(result.transactions));
    } catch (err) {
      if (gen !== previewGenRef.current) return;
      setError(getApiErrorMessage(err, 'expenses.errors.previewFailed'));
    } finally {
      if (gen === previewGenRef.current) {
        setLoading(false);
      }
    }
  };

  const updateRowOverride = (id: string, patch: Partial<RowOverride>) => {
    setOverrides((prev) => (prev[id] ? { ...prev, [id]: { ...prev[id], ...patch } } : prev));
  };

  const handleCommit = async () => {
    if (!preview) return;
    const commitGen = sessionGenRef.current;
    setCommitting(true);
    setError(null);
    try {
      const latestMonth =
        groupPreviewRowsByMonth(preview.transactions).at(-1)?.month ??
        preview.periodEnd?.slice(0, 7) ??
        undefined;
      await commitStatement(buildCommitStatementPayload(preview, overrides, accountLabel)).unwrap();
      if (!isMountedRef.current || commitGen !== sessionGenRef.current) return;
      resetAll();
      onCommitted(latestMonth);
      onClose();
    } catch (err) {
      if (!isMountedRef.current || commitGen !== sessionGenRef.current) return;
      setError(getApiErrorMessage(err, 'expenses.errors.commitFailed'));
    } finally {
      if (isMountedRef.current && commitGen === sessionGenRef.current) {
        setCommitting(false);
      }
    }
  };

  return (
    <Modal
      isOpen={isOpen}
      onClose={handleClose}
      maxWidthClass={preview ? 'max-w-5xl' : 'max-w-lg'}
      headerIcon={<FileSpreadsheet className="w-5 h-5 text-emerald-400 shrink-0" />}
      title={<span className="text-sm font-semibold text-zinc-100">{t('expenses.upload.title')}</span>}
      subtitle={t('expenses.upload.subtitle')}
    >
      <div className="p-5 space-y-4 overflow-y-auto">
        <ErrorBanner error={error} onDismiss={() => setError(null)} />

        {!preview ? (
          <StatementFileStep
            file={file}
            onFileSelected={handleFileSelected}
            bankProfile={bankProfile}
            onBankProfileChange={setBankProfile}
            accountLabel={accountLabel}
            onAccountLabelChange={setAccountLabel}
            useAi={useAi}
            onUseAiChange={setUseAi}
            status={status}
            loading={loading}
            onSubmit={handlePreview}
            onCancel={handleClose}
          />
        ) : (
          <StatementPreviewStep
            preview={preview}
            overrides={overrides}
            onOverrideChange={updateRowOverride}
            locale={locale}
            committing={committing}
            onBack={() => {
              setPreview(null);
              setError(null);
            }}
            onCommit={handleCommit}
          />
        )}
      </div>
    </Modal>
  );
};
