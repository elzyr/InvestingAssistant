import { useState, type KeyboardEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { ChevronDown, AlertTriangle, Pencil } from 'lucide-react';
import type { Position, TaxMode } from '../../types/dashboard.ts';
import { formatSignedFixedPercent } from '../../utils/format.ts';
import { Button } from '../common/Button.tsx';

const GRID_ROW_CLASS =
  'grid grid-cols-[minmax(140px,1.8fr)_80px_100px_110px_140px_32px] gap-x-4';

const PRICE_WARNINGS = [
  ['isPriceUnavailable', 'dashboard.priceUnavailable'],
  ['isPriceStale', 'dashboard.priceStale'],
  ['isCpiUnavailable', 'dashboard.bondCpiUnavailable'],
] as const;

type FxDecomposition = NonNullable<Position['fxDecomposition']>;

const FxBadge = ({ fx, nested }: { fx: FxDecomposition; nested?: boolean }) => {
  const { t } = useTranslation();
  return (
    <div
      className={`${nested ? 'mt-0.5' : 'mt-1'} flex items-center gap-1 font-mono text-[10px] text-zinc-400`}
    >
      <span
        className={`px-1.5 py-0.5 rounded border ${
          nested ? 'bg-zinc-800/60 border-zinc-700/40' : 'bg-zinc-800/80 border-zinc-700/50'
        }`}
      >
        {t('dashboard.market')}: {formatSignedFixedPercent(fx.marketReturnPct, 1)} · {t('dashboard.fx')}:{' '}
        {formatSignedFixedPercent(fx.fxReturnPct, 1)}
      </span>
    </div>
  );
};

const ProfitCell = ({ item }: { item: Pick<Position, 'isProfit' | 'profitFormatted' | 'profitPercentFormatted' | 'xirr'> }) => {
  const { t } = useTranslation();
  const returnText =
    item.xirr != null
      ? `${item.profitPercentFormatted} · ${formatSignedFixedPercent(item.xirr * 100, 1, false)} ${t('dashboard.annualizedReturn')}`
      : item.profitPercentFormatted;
  return (
    <div className="text-right font-mono text-xs">
      <span className={`font-bold block ${item.isProfit ? 'text-emerald-400' : 'text-rose-400'}`}>
        {item.profitFormatted}
      </span>
      <span
        className={`text-[11px] font-medium block ${item.isProfit ? 'text-emerald-400/90' : 'text-rose-400/90'}`}
      >
        {returnText}
      </span>
    </div>
  );
};

const EditButton = ({ onClick }: { onClick: () => void }) => {
  const { t } = useTranslation();
  return (
    <Button
      variant="icon"
      onClick={(e) => {
        e.stopPropagation();
        onClick();
      }}
      title={t('dashboard.editTransaction')}
    >
      <Pencil className="w-3.5 h-3.5" />
    </Button>
  );
};

interface PositionRowProps {
  position: Position;
  isExpanded: boolean;
  onToggle: () => void;
  onEditTransaction?: (transactionId: string) => void;
}

const PositionRow = ({
  position,
  isExpanded,
  onToggle,
  onEditTransaction,
}: PositionRowProps) => {
  const { t } = useTranslation();
  const subPositions = position.subPositions ?? [];
  const isExpandable = subPositions.length > (position.subPositionsType === 'bonds_yearly' ? 0 : 1);
  const singleTxId = !isExpandable && subPositions.length === 1 ? subPositions[0].transactionId : undefined;
  const priceWarning = PRICE_WARNINGS.find(([flag]) => position[flag])?.[1];

  return (
    <div className="group">
      <div
        {...(isExpandable
          ? {
              role: 'button',
              tabIndex: 0,
              'aria-expanded': isExpanded,
              onClick: onToggle,
              onKeyDown: (e: KeyboardEvent) => {
                if (e.key === 'Enter' || e.key === ' ') {
                  e.preventDefault();
                  onToggle();
                }
              },
            }
          : {})}
        className={`${GRID_ROW_CLASS} px-4 py-3 items-center transition-colors select-none ${
          isExpandable ? 'cursor-pointer hover:bg-elevated' : ''
        }`}
      >
        <div>
          <span className="font-bold text-white text-xs block tracking-tight">
            {position.ticker}
          </span>
          <span className="text-xs text-zinc-400">
            {position.quantityFormatted} • {position.name}
          </span>
          {position.fxDecomposition && <FxBadge fx={position.fxDecomposition} />}
        </div>

        <div className="text-right font-mono font-medium text-xs text-zinc-300">
          {position.sharePercent.toFixed(1)}%
        </div>

        <div className="text-right font-mono text-xs text-zinc-300 flex items-center justify-end gap-1">
          <span>{position.priceFormatted}</span>
          {priceWarning && (
            <span title={t(priceWarning)} className="inline-flex items-center">
              <AlertTriangle className="w-3.5 h-3.5 text-amber-400 shrink-0 cursor-help" />
            </span>
          )}
        </div>

        <div className="text-right font-mono font-bold text-xs text-white">
          {position.valueFormatted}
        </div>

        <ProfitCell item={position} />

        <div className="w-8 flex items-center justify-center">
          {onEditTransaction && singleTxId ? (
            <EditButton onClick={() => onEditTransaction(singleTxId)} />
          ) : (
            isExpandable && (
              <ChevronDown
                className={`w-4 h-4 text-zinc-400 group-hover:text-emerald-400 transition-transform duration-200 ${
                  isExpanded ? 'rotate-180 text-emerald-400' : ''
                }`}
              />
            )
          )}
        </div>
      </div>

      {isExpandable && isExpanded && (
        <div className="bg-canvas border-t border-b border-zinc-800/80 border-l-2 border-l-emerald-500/50 py-2.5 px-4 space-y-1.5">
          <div className="text-xs font-normal text-zinc-400 mb-2 flex items-center gap-1.5 font-sans">
            <span>
              {position.subPositionsType === 'bonds_yearly'
                ? t('dashboard.bondsYearlySplit')
                : t('dashboard.equityLotsSplit')}
            </span>
          </div>

          {subPositions.map((sub) => (
              <div
                key={sub.id}
                className={`${GRID_ROW_CLASS} py-1.5 items-center text-xs font-mono`}
              >
                <div>
                  <span className="text-zinc-100 font-semibold block">{sub.name}</span>
                  {sub.subName && (
                    <span className="text-zinc-400 text-[11px] block">{sub.subName}</span>
                  )}
                  {sub.fxDecomposition && <FxBadge fx={sub.fxDecomposition} nested />}
                </div>

                <div className="text-right font-mono">
                  {sub.sharePercent > 0 ? (
                    <>
                      <span className="text-xs text-zinc-300 font-medium block">
                        {sub.sharePercent.toFixed(1)}%
                      </span>
                      {sub.shareNote && (
                        <span className="text-[10px] text-zinc-400 block">{sub.shareNote}</span>
                      )}
                    </>
                  ) : (
                    <span className="text-zinc-500">—</span>
                  )}
                </div>

                <div className="text-right font-mono text-zinc-300 text-xs">
                  {sub.priceFormatted}
                </div>

                <div className="text-right font-mono font-bold text-white text-xs">
                  {sub.valueFormatted}
                </div>

                <ProfitCell item={sub} />

                <div className="w-8 flex items-center justify-center">
                  {sub.transactionId && onEditTransaction && (
                    <EditButton onClick={() => onEditTransaction(sub.transactionId!)} />
                  )}
                </div>
              </div>
          ))}
        </div>
      )}
    </div>
  );
};

interface PositionsTableProps {
  positions: Position[];
  taxMode: TaxMode;
  onAddTransaction?: () => void;
  onEditTransaction?: (transactionId: string) => void;
}

export const PositionsTable = ({
  positions,
  taxMode,
  onAddTransaction,
  onEditTransaction,
}: PositionsTableProps) => {
  const { t } = useTranslation();
  const [expandedIds, setExpandedIds] = useState<Set<string>>(() => new Set());

  const handleToggle = (id: string) => {
    setExpandedIds((prev) => {
      const next = new Set(prev);
      if (next.has(id)) {
        next.delete(id);
      } else {
        next.add(id);
      }
      return next;
    });
  };

  return (
    <div className="bg-card border border-zinc-800 rounded-xl overflow-hidden shadow-sm">
      <div className={`${GRID_ROW_CLASS} px-4 py-2.5 bg-panel border-b border-zinc-800 text-[11px] font-bold text-zinc-400 uppercase tracking-wider`}>
        <div>{t('dashboard.assetType')}</div>
        <div className="text-right">{t('dashboard.sharePct')}</div>
        <div className="text-right">{t('dashboard.priceRate')}</div>
        <div className="text-right">{t('dashboard.value')}</div>
        <div className="text-right">
          {t('dashboard.profitReturn')}{' '}
          <span className="text-[10px] text-zinc-500 font-mono font-normal">({taxMode.toLowerCase()})</span>
        </div>
        <div className="w-8"></div>
      </div>

      {positions.length === 0 ? (
        <div className="py-12 px-4 text-center">
          <p className="text-sm font-medium text-zinc-300">{t('dashboard.noPositionsMatch')}</p>
          <p className="text-xs text-zinc-500 max-w-sm mx-auto mt-1 mb-4">
            {t('dashboard.noPositionsHelp')}
          </p>
          {onAddTransaction && (
            <Button variant="primary" onClick={onAddTransaction} className="px-3">
              {t('dashboard.addTransaction')}
            </Button>
          )}
        </div>
      ) : (
        <div className="divide-y divide-zinc-800/80">
          {positions.map((pos) => (
            <PositionRow
              key={pos.id}
              position={pos}
              isExpanded={expandedIds.has(pos.id)}
              onToggle={() => handleToggle(pos.id)}
              onEditTransaction={onEditTransaction}
            />
          ))}
        </div>
      )}
    </div>
  );
};
