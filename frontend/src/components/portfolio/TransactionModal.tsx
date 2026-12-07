import React, { useId, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { ArrowDownRight, ArrowUpRight, Coins, Loader2, ShieldCheck, Trash2 } from 'lucide-react';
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
    activeClass: 'bg-emerald-500/15 border-emerald-500/60 text-emerald-300',
  },
  {
    type: 'SELL',
    labelKey: 'transactionModal.typeSell',
    icon: ArrowUpRight,
    activeClass: 'bg-rose-500/15 border-rose-500/60 text-rose-300',
  },
  {
    type: 'DIVIDEND',
    labelKey: 'transactionModal.typeDividend',
    icon: Coins,
    activeClass: 'bg-sky-500/15 border-sky-500/60 text-sky-300',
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
        <h2 className="text-sm font-semibold text-white flex items-center gap-2">
          {isBond && (
            <ShieldCheck
              className={`w-4 h-4 ${isEdit ? 'text-amber-400' : 'text-emerald-400'}`}
              strokeWidth={1.6}
            />
          )}
          <span>
            {isEdit
              ? `${t('transactionModal.editTitle')}: ${state.seriesName || selectedInstrument?.symbol || 'Instrument'}`
              : isBond
              ? t('transactionModal.buyBondTitle')
              : t('transactionModal.addTitle')}
          </span>
        </h2>
      }
    >
      <form onSubmit={handleSubmit} noValidate className="flex flex-col flex-1 min-h-0 overflow-hidden">
        <div className="p-5 space-y-4 overflow-y-auto flex-1">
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
              {!isEdit && <span className="text-xs text-slate-400 font-mono">{t('transactionModal.defaultToday')}</span>}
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
                    className={`flex items-center justify-center gap-1.5 h-9 px-3 rounded-lg text-xs font-medium border transition-colors duration-150 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 ${
                      state.transactionType === type
                        ? activeClass
                        : 'bg-chrome border-slate-700/60 text-slate-400 hover:border-slate-600 hover:text-slate-200'
                    }`}
                  >
                    <Icon className="w-3.5 h-3.5" strokeWidth={1.6} />
                    <span>{t(labelKey)}</span>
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
        </div>

        <div className="px-5 py-3.5 border-t border-slate-800/90 bg-chrome/60 flex justify-between items-center gap-2 shrink-0">
          {isEdit ? (
            <Button
              variant="danger"
              onClick={() => setConfirmDeleteOpen(true)}
              disabled={isBusy}
              className="font-medium"
            >
              <Trash2 className="w-3.5 h-3.5" strokeWidth={1.6} />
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
              variant="primary"
              type="submit"
              disabled={isBusy || !effectiveInstrumentId}
            >
              {isSubmitting && <Loader2 className="w-3.5 h-3.5 animate-spin" />}
              <span>{isEdit ? t('common.save') : isBond ? t('transactionModal.addBond') : t('common.save')}</span>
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
