import React from 'react';
import { useTranslation } from 'react-i18next';
import { Loader2 } from 'lucide-react';
import { formatNumber } from '../../utils/format.ts';
import { NumberField } from './NumberField.tsx';
import { SUPPORTED_CURRENCIES, type Currency } from '../../types/auth.ts';
import type { TransactionFormField, TransactionFormState } from './transactionFormReducer.ts';
import { FieldLabel, Select } from '../common/FormFields.tsx';

interface EquityTransactionFieldsProps {
  state: TransactionFormState;
  setField: <K extends TransactionFormField>(field: K, value: TransactionFormState[K]) => void;
}

export const EquityTransactionFields: React.FC<EquityTransactionFieldsProps> = ({
  state,
  setField,
}) => {
  const { t, i18n } = useTranslation();
  const { quantity, price, commission, fxFeePct, currency, defaultCurrency, loadingPrice } = state;
  const parsedQty = parseFloat(quantity);
  const parsedTotal = parseFloat(price);
  const unitPrice =
    Number.isFinite(parsedQty) && parsedQty > 0 && Number.isFinite(parsedTotal) && parsedTotal > 0
      ? parsedTotal / parsedQty
      : null;

  return (
    <>
      <div className="grid grid-cols-2 gap-3">
        <NumberField
          label={t('transactionModal.quantity')}
          value={quantity}
          onChange={(v) => setField('quantity', v)}
          step="any"
          min="0.0001"
          placeholder="10"
        />
        <NumberField
          label={
            <span className="flex justify-between items-center">
              <span>{t('transactionModal.price')} ({currency})</span>
              {loadingPrice && <Loader2 className="w-3 h-3 text-slate-400 animate-spin" />}
            </span>
          }
          value={price}
          onChange={(v) => setField('price', v)}
          step="any"
          min="0.0001"
          placeholder="1000.00"
          hint={
            unitPrice !== null
              ? t('transactionModal.unitPriceHint', {
                  price: formatNumber(unitPrice, i18n.language, {
                    minimumFractionDigits: 2,
                    maximumFractionDigits: 6,
                  }),
                  currency,
                })
              : undefined
          }
        />
      </div>

      <div className="grid grid-cols-2 gap-3">
        <NumberField
          label={`${t('transactionModal.commission')} (${currency})`}
          value={commission}
          onChange={(v) => setField('commission', v)}
          step="any"
          min="0"
          placeholder="0"
          required={false}
        />
        <div>
          <FieldLabel>{t('transactionModal.currency')}</FieldLabel>
          <Select
            value={currency}
            onChange={(e) => setField('currency', e.target.value as Currency)}
            variant="compact"
            className="font-mono"
          >
            {SUPPORTED_CURRENCIES.map((cur) => (
              <option key={cur} value={cur}>
                {cur}
              </option>
            ))}
          </Select>
        </div>
      </div>

      <NumberField
        label={t('transactionModal.fxFeePct')}
        value={fxFeePct}
        onChange={(v) => setField('fxFeePct', v)}
        step="0.01"
        min="0"
        max="100"
        placeholder="0.50"
        required={false}
        hint={currency !== defaultCurrency ? t('transactionModal.fxFeeHint') : undefined}
      />
    </>
  );
};
