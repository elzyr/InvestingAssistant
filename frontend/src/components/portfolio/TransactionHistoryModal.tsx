import React, { useState, useMemo } from 'react';
import { useTranslation } from 'react-i18next';
import {
  Search,
  Pencil,
  Trash2,
  ArrowDownRight,
  ArrowUpRight,
  Sparkles,
  Loader2,
} from 'lucide-react';
import { Modal } from '../common/Modal.tsx';
import { ConfirmModal } from '../common/ConfirmModal.tsx';
import { ErrorBanner } from '../common/ErrorBanner.tsx';
import { getApiErrorMessage } from '../../api/baseApi.ts';
import { useDeleteTransactionMutation } from '../../api/portfolioApi.ts';
import { formatNumber, toLocale } from '../../utils/format.ts';
import { getInstrumentDisplayName } from '../../utils/domain/assets.ts';
import { formatDisplayDate } from '../../utils/domain/dates.ts';
import type { TransactionResponse, TransactionType } from '../../types/portfolio.ts';
import type { InstrumentResponse } from '../../types/instrument.ts';
import { Th, Thead } from '../common/Table.tsx';
import { Input } from '../common/FormFields.tsx';
import { Button } from '../common/Button.tsx';

type HistoryFilterType = 'ALL' | TransactionType;

const TX_BADGE_CONFIG: Record<
  TransactionType,
  { badgeClass: string; activeBtnClass: string; Icon: typeof ArrowUpRight; labelKey: string }
> = {
  BUY: {
    badgeClass: 'bg-emerald-500/15 text-emerald-400 border border-emerald-500/30',
    activeBtnClass: 'bg-emerald-500/20 text-emerald-300 font-semibold border border-emerald-500/30',
    Icon: ArrowUpRight,
    labelKey: 'transactionHistory.filterBuy',
  },
  SELL: {
    badgeClass: 'bg-rose-500/15 text-rose-400 border border-rose-500/30',
    activeBtnClass: 'bg-rose-500/20 text-rose-300 font-semibold border border-rose-500/30',
    Icon: ArrowDownRight,
    labelKey: 'transactionHistory.filterSell',
  },
  DIVIDEND: {
    badgeClass: 'bg-blue-500/15 text-blue-400 border border-blue-500/30',
    activeBtnClass: 'bg-blue-500/20 text-blue-300 font-semibold border border-blue-500/30',
    Icon: Sparkles,
    labelKey: 'transactionHistory.filterDividend',
  },
};

const FILTER_OPTIONS: { type: HistoryFilterType; labelKey: string; activeClass: string }[] = [
  { type: 'ALL', labelKey: 'transactionHistory.filterAll', activeClass: 'bg-zinc-800 text-white font-semibold' },
  ...(['BUY', 'SELL', 'DIVIDEND'] as TransactionType[]).map((type) => ({
    type,
    labelKey: TX_BADGE_CONFIG[type].labelKey,
    activeClass: TX_BADGE_CONFIG[type].activeBtnClass,
  })),
];

interface TransactionRowProps {
  tx: TransactionResponse;
  instrument?: InstrumentResponse;
  baseCurrency: string;
  language: string;
  isDeleting: boolean;
  onEdit: () => void;
  onDelete: () => void;
}

const TransactionRow: React.FC<TransactionRowProps> = ({
  tx,
  instrument,
  baseCurrency,
  language,
  isDeleting,
  onEdit,
  onDelete,
}) => {
  const { t } = useTranslation();
  const locale = toLocale(language);
  const badge = TX_BADGE_CONFIG[tx.transactionType];
  const BadgeIcon = badge.Icon;
  const fxVal =
    tx.exchangeRateToBase ||
    (tx.baseAmount && tx.quantity * tx.price > 0
      ? tx.baseAmount / (tx.quantity * tx.price)
      : undefined);

  return (
    <tr className="hover:bg-zinc-800/40 transition">
      <td className="py-2.5 px-3 whitespace-nowrap text-zinc-400">
        {formatDisplayDate(tx.executedAt, locale)}
      </td>
      <td className="py-2.5 px-3 font-sans">
        <span className="font-bold text-white block">{tx.seriesName || instrument?.symbol || 'UNKNOWN'}</span>
        {instrument && (
          <span className="text-[11px] text-zinc-400 truncate block max-w-[200px]">
            {getInstrumentDisplayName(instrument, t)}
          </span>
        )}
      </td>
      <td className="py-2.5 px-3 whitespace-nowrap">
        <span className={`inline-flex items-center gap-1 px-2 py-0.5 rounded text-[10px] font-bold uppercase ${badge.badgeClass}`}>
          <BadgeIcon className="w-3 h-3" />
          {t(badge.labelKey)}
        </span>
      </td>
      <td className="py-2.5 px-3 text-right text-zinc-200">{formatNumber(tx.quantity, locale, { maximumFractionDigits: 8 })}</td>
      <td className="py-2.5 px-3 text-right text-zinc-200">
        {formatNumber(tx.price, locale, { minimumFractionDigits: 2, maximumFractionDigits: 2 })} {tx.currency}
      </td>
      <td className="py-2.5 px-3 text-right text-zinc-400">
        {tx.commission ? `${formatNumber(tx.commission, locale, { minimumFractionDigits: 2, maximumFractionDigits: 2 })} ${tx.currency}` : '—'}
      </td>
      <td className="py-2.5 px-3 text-right font-bold text-white">
        {tx.baseAmount != null
          ? `${formatNumber(tx.baseAmount, locale, { maximumFractionDigits: 2 })} ${baseCurrency}`
          : '—'}
      </td>
      <td className="py-2.5 px-3 text-right text-zinc-400">
        {tx.currency !== baseCurrency && fxVal ? fxVal.toFixed(4) : '—'}
      </td>
      <td className="py-2.5 px-3 text-center whitespace-nowrap">
        <div className="flex items-center justify-center gap-1.5">
          <Button
            variant="icon"
            onClick={onEdit}
            title={t('transactionHistory.edit')}
            aria-label={t('transactionHistory.edit')}
          >
            <Pencil className="w-3.5 h-3.5" />
          </Button>
          <Button
            variant="icon"
            disabled={isDeleting}
            onClick={onDelete}
            className="hover:text-rose-400 hover:bg-rose-500/10"
            title={t('common.delete')}
            aria-label={t('common.delete')}
          >
            {isDeleting ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <Trash2 className="w-3.5 h-3.5" />}
          </Button>
        </div>
      </td>
    </tr>
  );
};

interface TransactionHistoryModalProps {
  isOpen: boolean;
  onClose: () => void;
  portfolioId: string;
  transactions: TransactionResponse[];
  instruments: Record<string, InstrumentResponse>;
  baseCurrency: string;
  onEditTransaction: (tx: TransactionResponse) => void;
}

const TransactionHistoryContent: React.FC<Omit<TransactionHistoryModalProps, 'isOpen'>> = ({
  onClose,
  portfolioId,
  transactions,
  instruments,
  baseCurrency,
  onEditTransaction,
}) => {
  const { t, i18n } = useTranslation();
  const [deleteTransaction] = useDeleteTransactionMutation();
  const [searchQuery, setSearchQuery] = useState('');
  const [filterType, setFilterType] = useState<HistoryFilterType>('ALL');
  const [deletingId, setDeletingId] = useState<string | null>(null);
  const [pendingDeleteId, setPendingDeleteId] = useState<string | null>(null);
  const [deleteError, setDeleteError] = useState<string | null>(null);

  const filteredTransactions = useMemo(() => {
    const query = searchQuery.toLowerCase().trim();
    return transactions.filter((tx) => {
      if (filterType !== 'ALL' && tx.transactionType !== filterType) return false;
      if (!query) return true;
      const inst = instruments[tx.instrumentId];
      return [inst?.symbol, inst?.name, tx.seriesName].some((v) => v?.toLowerCase().includes(query));
    });
  }, [transactions, filterType, searchQuery, instruments]);

  const handleDelete = async (txId: string) => {
    setDeletingId(txId);
    setDeleteError(null);
    try {
      await deleteTransaction({ portfolioId, transactionId: txId }).unwrap();
    } catch (err: unknown) {
      setDeleteError(getApiErrorMessage(err, t('errors.deleteTransaction')));
    } finally {
      setDeletingId(null);
    }
  };

  return (
    <>
      <ErrorBanner error={deleteError} className="mx-6 mt-4" />

      <div className="p-4 border-b border-zinc-800/80 flex flex-wrap items-center justify-between gap-3 bg-chrome">
        <div className="relative flex-1 min-w-[200px] max-w-md">
          <Search className="w-4 h-4 text-zinc-400 absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none" />
          <Input
            variant="compact"
            type="text"
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            aria-label={t('transactionHistory.searchPlaceholder')}
            placeholder={t('transactionHistory.searchPlaceholder')}
            className="border-zinc-700/80 pl-9 py-1.5"
          />
        </div>

        <div className="flex items-center gap-1 bg-zinc-900 p-0.5 rounded-lg border border-zinc-800 text-xs">
          {FILTER_OPTIONS.map(({ type, labelKey, activeClass }) => (
            <button
              key={type}
              onClick={() => setFilterType(type)}
              className={`px-3 py-1 rounded-md transition ${
                filterType === type ? activeClass : 'text-zinc-400 hover:text-zinc-200'
              }`}
            >
              {t(labelKey)}
            </button>
          ))}
        </div>
      </div>

      <div className="flex-1 overflow-y-auto p-4">
        {filteredTransactions.length === 0 ? (
          <div className="py-16 text-center text-zinc-400 text-xs font-medium">
            {t('transactionHistory.empty')}
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-xs text-left border-collapse">
              <Thead className="bg-zinc-900/40">
                <tr>
                  <Th>{t('transactionHistory.colDate')}</Th>
                  <Th>{t('transactionHistory.colAsset')}</Th>
                  <Th>{t('transactionHistory.colType')}</Th>
                  <Th align="right">{t('transactionHistory.colQuantity')}</Th>
                  <Th align="right">{t('transactionHistory.colPrice')}</Th>
                  <Th align="right">{t('transactionHistory.colCommission')}</Th>
                  <Th align="right">{t('transactionHistory.colTotalBase')}</Th>
                  <Th align="right">{t('transactionHistory.colExchangeRate')}</Th>
                  <Th align="center">{t('transactionHistory.colActions')}</Th>
                </tr>
              </Thead>
              <tbody className="divide-y divide-zinc-800/60 font-mono">
                {filteredTransactions.map((tx) => (
                  <TransactionRow
                    key={tx.id}
                    tx={tx}
                    instrument={instruments[tx.instrumentId]}
                    baseCurrency={baseCurrency}
                    language={i18n.language}
                    isDeleting={deletingId === tx.id}
                    onEdit={() => {
                      onEditTransaction(tx);
                      onClose();
                    }}
                    onDelete={() => setPendingDeleteId(tx.id)}
                  />
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
      <ConfirmModal
        isOpen={pendingDeleteId !== null}
        message={t('transactionHistory.confirmDelete')}
        onConfirm={() => {
          const id = pendingDeleteId;
          setPendingDeleteId(null);
          if (id) void handleDelete(id);
        }}
        onCancel={() => setPendingDeleteId(null)}
      />
    </>
  );
};

export const TransactionHistoryModal: React.FC<TransactionHistoryModalProps> = ({
  isOpen,
  onClose,
  portfolioId,
  transactions,
  instruments,
  baseCurrency,
  onEditTransaction,
}) => {
  const { t } = useTranslation();

  if (!isOpen) return null;

  return (
    <Modal
      isOpen={true}
      onClose={onClose}
      maxWidthClass="max-w-5xl"
      panelClassName="relative max-h-[90vh] bg-panel border border-zinc-800 rounded-2xl shadow-2xl flex flex-col overflow-hidden"
      headerClassName="flex items-center justify-between px-6 py-4 border-b border-zinc-800/80 bg-card shrink-0"
      title={
        <h2 className="text-lg font-bold text-white tracking-tight">
          {t('transactionHistory.title')}
        </h2>
      }
      subtitle={`${t('transactionHistory.subtitle')} (${transactions.length})`}
      closeTitle={t('common.close')}
    >
      <TransactionHistoryContent
        onClose={onClose}
        portfolioId={portfolioId}
        transactions={transactions}
        instruments={instruments}
        baseCurrency={baseCurrency}
        onEditTransaction={onEditTransaction}
      />
    </Modal>
  );
};
