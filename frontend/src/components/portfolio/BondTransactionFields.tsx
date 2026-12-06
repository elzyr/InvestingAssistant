import React from 'react';
import { useTranslation } from 'react-i18next';
import { Sparkles } from 'lucide-react';
import { formatNumber } from '../../utils/format.ts';
import type { BondFamilyResponse } from '../../types/instrument.ts';
import type { TransactionFormField, TransactionFormState } from './transactionFormReducer.ts';
import { FieldLabel, Input, Select } from '../common/FormFields.tsx';
import { NumberField } from './NumberField.tsx';

type SetField = <K extends TransactionFormField>(field: K, value: TransactionFormState[K]) => void;

const INTEREST_TYPES = [
  { value: 'FIXED' as const, labelKey: 'transactionModal.fixed' },
  { value: 'INFLATION' as const, labelKey: 'transactionModal.inflation' },
];

const ReadOnlyBox: React.FC<{
  label: string;
  value: React.ReactNode;
  valueClassName?: string;
  hint?: string;
}> = ({ label, value, valueClassName = 'text-emerald-400 font-mono', hint }) => (
  <div>
    <FieldLabel>{label}</FieldLabel>
    <div className={`w-full bg-zinc-900/60 border border-zinc-800 rounded px-3 py-2 text-xs flex items-center h-[34px] ${valueClassName}`}>
      {value}
    </div>
    {hint && (
      <span className="text-[10px] text-zinc-400 font-mono block mt-1">
        {hint}
      </span>
    )}
  </div>
);

interface BondMetadataFieldsProps {
  state: TransactionFormState;
  isEdit: boolean;
  onSeriesNameChange: (val: string) => void;
  setField: SetField;
}

export const BondMetadataFields: React.FC<BondMetadataFieldsProps> = ({
  state,
  isEdit,
  onSeriesNameChange,
  setField,
}) => {
  const { t } = useTranslation();

  return (
    <>
      <div>
        <div className="flex justify-between items-center mb-1.5">
          <FieldLabel className="mb-0">
            {t('transactionModal.seriesName')} <span className="text-rose-400">*</span>
          </FieldLabel>
          <span className="text-[10px] text-amber-400/90 font-mono flex items-center gap-1">
            <Sparkles className="w-3 h-3" aria-hidden="true" /> {t('transactionModal.autoFill')}
          </span>
        </div>
        <Input
          variant="compact"
          type="text"
          required
          value={state.seriesName}
          onChange={(e) => onSeriesNameChange(e.target.value)}
          className="font-mono uppercase"
          placeholder={t('transactionModal.seriesPlaceholder')}
        />
        {!isEdit && (
          <span className="text-[10px] text-zinc-400 block mt-1">
            {t('transactionModal.seriesHint')}
          </span>
        )}
      </div>

      {state.transactionType === 'BUY' && (
        <div>
          <FieldLabel>{t('transactionModal.interestType')}</FieldLabel>
          <div className="grid grid-cols-2 gap-2">
            {INTEREST_TYPES.map(({ value, labelKey }) => (
              <button
                key={value}
                type="button"
                onClick={() => setField('interestType', value)}
                className={`py-2 px-3 rounded-lg text-xs font-semibold border transition cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 ${
                  state.interestType === value
                    ? 'bg-amber-950/60 border-amber-600 text-amber-300'
                    : 'bg-zinc-900 border-zinc-800 text-zinc-400 hover:border-zinc-700'
                }`}
              >
                {t(labelKey)}
              </button>
            ))}
          </div>
        </div>
      )}
    </>
  );
};

interface BondAmountsFieldsProps {
  state: TransactionFormState;
  isEdit: boolean;
  bondFamilies: readonly BondFamilyResponse[];
  setField: SetField;
}

export const BondAmountsFields: React.FC<BondAmountsFieldsProps> = ({
  state,
  isEdit,
  bondFamilies,
  setField,
}) => {
  const { t, i18n } = useTranslation();
  const { transactionType, quantity, price, commission, currency, interestType, bondRate, bondMargin, termMonths } = state;
  const selectedFamily = bondFamilies.find((f) => f.termMonths === Number(termMonths || '36'));
  const parsedQty = parseFloat(quantity) || 0;
  const unitCurrency = currency || 'PLN';

  if (transactionType === 'SELL') {
    return (
      <>
        <div className="grid grid-cols-2 gap-3">
          <NumberField
            label={t('transactionModal.sellQuantity')}
            value={quantity}
            onChange={(v) => setField('quantity', v)}
            step="1"
            min="1"
            placeholder="10"
          />
          <NumberField
            label={t('transactionModal.sellPrice')}
            value={price}
            onChange={(v) => setField('price', v)}
            step="0.01"
            min="0"
            placeholder="100.00"
          />
        </div>
        <div className="grid grid-cols-2 gap-3">
          <ReadOnlyBox
            label={t('transactionModal.totalPayout')}
            value={`${formatNumber(parsedQty * (parseFloat(price) || 0), i18n.language, { minimumFractionDigits: 2 })} ${unitCurrency}`}
          />
          <NumberField
            label={t('transactionModal.commissionFee')}
            value={commission}
            onChange={(v) => setField('commission', v)}
            step="0.01"
            min="0"
            placeholder="0.00"
            required={false}
          />
        </div>
      </>
    );
  }

  return (
    <>
      <div className="grid grid-cols-2 gap-3">
        <NumberField
          label={t('transactionModal.nominalUnits')}
          value={quantity}
          onChange={(v) => setField('quantity', v)}
          step="1"
          min="1"
          placeholder="10"
          hint={!isEdit ? t('transactionModal.nominalPriceNote') : undefined}
        />
        <ReadOnlyBox
          label={t('transactionModal.nominalValue')}
          value={`${formatNumber(parsedQty * 100, i18n.language, { minimumFractionDigits: 2 })} ${unitCurrency}`}
          hint={!isEdit ? t('transactionModal.amountToPay') : undefined}
        />
      </div>

      <div className="grid grid-cols-2 gap-3">
        <NumberField
          label={interestType === 'INFLATION' ? t('transactionModal.bondRateFirstYear') : t('transactionModal.bondRateAnnual')}
          value={bondRate}
          onChange={(v) => setField('bondRate', v)}
          step="0.01"
          min="0"
          placeholder="6.50"
        />
        {interestType === 'INFLATION' ? (
          <NumberField
            label={t('transactionModal.bondMargin')}
            value={bondMargin}
            onChange={(v) => setField('bondMargin', v)}
            step="0.01"
            min="0"
            placeholder="1.25"
          />
        ) : (
          <ReadOnlyBox
            label={t('transactionModal.couponType')}
            valueClassName="text-zinc-400 font-sans"
            value={
              selectedFamily?.rateType === 'NBP_REF'
                ? t('dashboard.variableRate')
                : t('transactionModal.fixedRate')
            }
          />
        )}
      </div>

      <div>
        <FieldLabel>{t('transactionModal.termMonths')}</FieldLabel>
        <Select
          value={termMonths || '36'}
          onChange={(e) => setField('termMonths', e.target.value)}
          variant="compact"
          className="font-sans"
        >
          {bondFamilies.map((family) => (
            <option key={family.termMonths} value={String(family.termMonths)}>
              {t(`transactionModal.termMonthsOption${family.family}`)}
            </option>
          ))}
        </Select>
      </div>
    </>
  );
};
