import React, { useId, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { ArrowDownRight, ArrowUpRight, Loader2, ShieldCheck, Sparkles, Trash2 } from 'lucide-react';
import { Modal } from '../common/Modal.tsx';
import { ConfirmModal } from '../common/ConfirmModal.tsx';
import { ErrorBanner } from '../common/ErrorBanner.tsx';
import { InstrumentPicker } from './InstrumentPicker.tsx';
import { BondAmountsFields, BondMetadataFields } from './BondTransactionFields.tsx';
import { EquityTransactionFields } from './EquityTransactionFields.tsx';
import { getTodayLocalDateStr } from './transactionFormReducer.ts';
import { useTransactionForm } from './useTransactionForm.ts';
import type { InstrumentResponse } from '../../types/instrument.ts';
import type { Currency } from '../../types/auth.ts';
import type { TransactionResponse, TransactionType } from '../../types/portfolio.ts';
import { FieldLabel, Input } from '../common/FormFields.tsx';
import { Button } from '../common/Button.tsx';

const TRANSACTION_TYPES: {
  type: TransactionType;
  labelKey: string;
  icon: typeof ArrowDownRight;
  activeClass: string;
  equityOnly?: boolean;
}[] = [
  {
    type: 'BUY',
    labelKey: 'transactionModal.typeBuy',
    icon: ArrowDownRight,
    activeClass: 'bg-emerald-950/60 border-emerald-600 text-emerald-300',
  },
  {
    type: 'SELL',
    labelKey: 'transactionModal.typeSell',
    icon: ArrowUpRight,
    activeClass: 'bg-rose-950/60 border-rose-600 text-rose-300',
  },
  {
    type: 'DIVIDEND',
    labelKey: 'transactionModal.typeDividend',
    icon: Sparkles,
    activeClass: 'bg-blue-950/60 border-blue-600 text-blue-300',
    equityOnly: true,
  },
];

interface TransactionModalProps {
  isOpen: boolean;
  onClose: () => void;
  onSuccess?: (action: 'create' | 'update' | 'delete') => void;
  portfolioId: string;
  defaultCurrency?: Currency;
  transaction?: TransactionResponse | null;
  instrument?: InstrumentResponse;
}

export const TransactionModal: React.FC<TransactionModalProps> = ({
  isOpen,
  onClose,
  onSuccess,
  portfolioId,
  defaultCurrency = 'PLN',
  transaction,
  instrument,
}) => {
  if (!isOpen) return null;

  return (
    <TransactionModalContent
      key={`${transaction?.id ?? 'new'}-${instrument?.id ?? ''}`}
      onClose={onClose}
      onSuccess={onSuccess}
      portfolioId={portfolioId}
      defaultCurrency={defaultCurrency}
      transaction={transaction}
      instrument={instrument}
    />
  );
};

const TransactionModalContent: React.FC<Omit<TransactionModalProps, 'isOpen'>> = ({
  onClose,
  onSuccess,
  portfolioId,
  defaultCurrency = 'PLN',
  transaction,
  instrument,
}) => {
  const { t } = useTranslation();
  const dateId = useId();
  const [confirmDeleteOpen, setConfirmDeleteOpen] = useState(false);
  const [confirmDiscardOpen, setConfirmDiscardOpen] = useState(false);
  const {
    state,
    setField,
    setError,
    isEdit,
    isBond,
    isSubmitting,
    isDeleting,
    effectiveInstrumentId,
    selectedInstrument,
    cachedInstruments,
    ownedInstrumentIds,
    ownedSymbols,
    handleInstrumentSelect,
    handleSeriesNameChange,
    bondFamilies,
    handleSubmit,
    handleDelete,
  } = useTransactionForm({
    onClose,
    onSuccess,
    portfolioId,
    defaultCurrency,
    transaction,
    instrument,
  });

  const isBusy = isSubmitting || isDeleting;
  const requestClose = () => {
    if (isBusy) return;
    if (state.isDirty) {
      setConfirmDiscardOpen(true);
      return;
    }
    onClose();
  };

  return (
    <Modal
      isOpen={true}
      onClose={requestClose}
      closeOnBackdropClick={false}
      closeTitle={t('common.cancel')}
      title={
        <h2 className="text-sm font-semibold uppercase tracking-wider text-white flex items-center gap-2">
          {isBond && <ShieldCheck className={`w-4 h-4 ${isEdit ? 'text-amber-400' : 'text-emerald-400'}`} />}
          {isEdit
            ? `${t('transactionModal.editTitle')}: ${state.seriesName || selectedInstrument?.symbol || 'Instrument'}`
            : isBond
            ? t('transactionModal.buyBondTitle')
            : t('transactionModal.addTitle')}
        </h2>
      }
    >
      <form onSubmit={handleSubmit} noValidate className="p-5 space-y-4 overflow-y-auto">
        <ErrorBanner error={state.error} />

        {!isEdit && (
          <InstrumentPicker
            effectiveInstrumentId={effectiveInstrumentId}
            selectedInstrument={selectedInstrument}
            cachedInstruments={cachedInstruments}
            ownedInstrumentIds={ownedInstrumentIds}
            ownedSymbols={ownedSymbols}
            onSelectInstrument={handleInstrumentSelect}
            onError={setError}
          />
        )}

        {isBond && (
          <BondMetadataFields
            state={state}
            isEdit={isEdit}
            onSeriesNameChange={handleSeriesNameChange}
            setField={setField}
          />
        )}

        <div>
          <FieldLabel htmlFor={dateId} className="flex justify-between">
            <span>{t('transactionModal.date')}</span>
            {!isEdit && <span className="text-[10px] text-zinc-400 font-mono">{t('transactionModal.defaultToday')}</span>}
          </FieldLabel>
          <Input
            id={dateId}
            type="date"
            max={getTodayLocalDateStr()}
            value={state.transactionDate}
            onChange={(e) => setField('transactionDate', e.target.value)}
            variant="compact"
            className="font-mono cursor-pointer"
          />
        </div>

        <div>
          <FieldLabel>{t('transactionModal.typeLabel')}</FieldLabel>
          <div className={`grid ${isBond ? 'grid-cols-2' : 'grid-cols-3'} gap-2`}>
            {TRANSACTION_TYPES.filter((item) => !isBond || !item.equityOnly).map(
              ({ type, labelKey, icon: Icon, activeClass }) => (
                <button
                  key={type}
                  type="button"
                  aria-pressed={state.transactionType === type}
                  onClick={() => setField('transactionType', type)}
                  className={`flex items-center justify-center gap-1.5 py-2 px-3 rounded-lg text-xs font-semibold border transition cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 ${
                    state.transactionType === type
                      ? activeClass
                      : 'bg-zinc-900 border-zinc-800 text-zinc-400 hover:border-zinc-700'
                  }`}
                >
                  <Icon className="w-3.5 h-3.5" />
                  {t(labelKey)}
                </button>
              )
            )}
          </div>
        </div>

        {isBond ? (
          <BondAmountsFields
            state={state}
            isEdit={isEdit}
            bondFamilies={bondFamilies}
            setField={setField}
          />
        ) : (
          <EquityTransactionFields state={state} setField={setField} />
        )}

        <div className="pt-3 border-t border-zinc-800 flex justify-between items-center gap-2 shrink-0">
          {isEdit ? (
            <Button
              variant="danger"
              onClick={() => setConfirmDeleteOpen(true)}
              disabled={isBusy}
              className="flex items-center gap-1.5 px-3 font-medium"
            >
              <Trash2 className="w-3.5 h-3.5" />
              <span>{t('common.delete')}</span>
            </Button>
          ) : (
            <div />
          )}

          <div className="flex gap-2">
            <Button variant="secondary" onClick={requestClose}>
              {t('common.cancel')}
            </Button>
            <Button
              variant="light"
              type="submit"
              disabled={isBusy || !effectiveInstrumentId}
              className="flex items-center gap-1.5 px-4 py-1.5 bg-white hover:bg-zinc-200 text-xs"
            >
              {isSubmitting && <Loader2 className="w-3.5 h-3.5 animate-spin" />}
              {isEdit ? t('common.save') : isBond ? t('transactionModal.addBond') : t('common.save')}
            </Button>
          </div>
        </div>
      </form>
      <ConfirmModal
        isOpen={confirmDeleteOpen}
        message={t('transactionModal.confirmDelete')}
        onConfirm={() => {
          setConfirmDeleteOpen(false);
          void handleDelete();
        }}
        onCancel={() => setConfirmDeleteOpen(false)}
      />
      <ConfirmModal
        isOpen={confirmDiscardOpen}
        title={t('common.discardChangesTitle')}
        message={t('common.discardChangesMessage')}
        confirmLabel={t('common.discard')}
        onConfirm={() => {
          setConfirmDiscardOpen(false);
          onClose();
        }}
        onCancel={() => setConfirmDiscardOpen(false)}
      />
    </Modal>
  );
};
