import React, { useId, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { Loader2, FolderPlus } from 'lucide-react';
import { Modal } from '../common/Modal.tsx';
import { ErrorBanner } from '../common/ErrorBanner.tsx';
import { FieldLabel, Input, Select } from '../common/FormFields.tsx';
import { Button } from '../common/Button.tsx';
import { useAppDispatch } from '../../store/store.ts';
import { setActivePortfolioId } from '../../store/slices/portfolio.slice.ts';
import { getApiErrorMessage } from '../../api/baseApi.ts';
import { useCreatePortfolioMutation } from '../../api/portfolioApi.ts';
import { SUPPORTED_CURRENCIES, type Currency } from '../../types/auth.ts';

interface CreatePortfolioModalProps {
  isOpen: boolean;
  onClose: () => void;
  defaultCurrency?: Currency;
}

interface CreatePortfolioFormProps {
  onClose: () => void;
  defaultCurrency: Currency;
}

const CreatePortfolioForm: React.FC<CreatePortfolioFormProps> = ({
  onClose,
  defaultCurrency,
}) => {
  const { t } = useTranslation();
  const formId = useId();
  const dispatch = useAppDispatch();
  const [createPortfolio, { isLoading: submitting }] = useCreatePortfolioMutation();
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [baseCurrency, setBaseCurrency] = useState<Currency>(defaultCurrency);
  const [error, setError] = useState<string | null>(null);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!name.trim()) {
      setError(t('portfolioModal.nameRequired'));
      return;
    }

    setError(null);

    try {
      const created = await createPortfolio({
        name: name.trim(),
        description: description.trim() || undefined,
        baseCurrency,
      }).unwrap();
      dispatch(setActivePortfolioId(created.id));

      onClose();
    } catch (err: unknown) {
      setError(getApiErrorMessage(err, t('errors.createPortfolio')));
    }
  };

  return (
    <form onSubmit={handleSubmit} className="p-5 space-y-4">
      <ErrorBanner
        error={error}
        className="rounded-lg bg-rose-500/10 border-rose-500/20 text-rose-400 font-mono"
      />

      <div>
        <FieldLabel htmlFor={`${formId}-1`} tone="strong">
          {t('portfolioModal.nameLabel')} <span className="text-rose-400">*</span>
        </FieldLabel>
        <Input
          id={`${formId}-1`}
          type="text"
          variant="compact"
          value={name}
          onChange={(e) => setName(e.target.value)}
          placeholder={t('portfolioModal.namePlaceholder')}
          className="rounded-lg text-zinc-200 placeholder-zinc-500"
          autoFocus
        />
      </div>

      <div>
        <FieldLabel htmlFor={`${formId}-2`} tone="strong">
          {t('portfolioModal.descLabel')}
        </FieldLabel>
        <Input
          id={`${formId}-2`}
          type="text"
          variant="compact"
          value={description}
          onChange={(e) => setDescription(e.target.value)}
          placeholder={t('portfolioModal.descPlaceholder')}
          className="rounded-lg text-zinc-200 placeholder-zinc-500"
        />
      </div>

      <div>
        <FieldLabel htmlFor={`${formId}-3`} tone="strong">
          {t('portfolioModal.currencyLabel')}
        </FieldLabel>
        <Select
          id={`${formId}-3`}
          variant="compact"
          value={baseCurrency}
          onChange={(e) => setBaseCurrency(e.target.value as Currency)}
          className="font-mono rounded-lg text-zinc-200"
        >
          {SUPPORTED_CURRENCIES.map((cur) => (
            <option key={cur} value={cur}>
              {t(`common.currencies.${cur.toLowerCase()}`)}
            </option>
          ))}
        </Select>
      </div>

      <div className="pt-2 flex items-center justify-end gap-2 border-t border-zinc-800/60">
        <Button variant="secondary" onClick={onClose} disabled={submitting}>
          {t('common.cancel')}
        </Button>
        <Button
          variant="success"
          type="submit"
          disabled={submitting || !name.trim()}
          className="flex items-center gap-1.5 px-4 disabled:opacity-50"
        >
          {submitting && <Loader2 className="w-3.5 h-3.5 animate-spin" />}
          <span>{t('portfolioModal.submit')}</span>
        </Button>
      </div>
    </form>
  );
};

export const CreatePortfolioModal: React.FC<CreatePortfolioModalProps> = ({
  isOpen,
  onClose,
  defaultCurrency = 'PLN',
}) => {
  const { t } = useTranslation();

  if (!isOpen) return null;

  return (
    <Modal
      isOpen={true}
      onClose={onClose}
      panelClassName="relative bg-zinc-950 border border-zinc-800 rounded-xl shadow-2xl overflow-hidden"
      headerClassName="flex items-center justify-between px-5 py-4 border-b border-zinc-800/80 bg-zinc-900/40"
      headerIcon={
        <div className="p-1.5 rounded-lg bg-emerald-500/10 text-emerald-400 border border-emerald-500/20">
          <FolderPlus className="w-4 h-4" />
        </div>
      }
      title={<h2 className="text-sm font-semibold text-zinc-100">{t('portfolioModal.createTitle')}</h2>}
      subtitle={t('portfolioModal.createSubtitle')}
      closeTitle={t('common.cancel')}
    >
      <CreatePortfolioForm onClose={onClose} defaultCurrency={defaultCurrency} />
    </Modal>
  );
};
