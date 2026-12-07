import { useState, type KeyboardEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { ChevronDown, AlertTriangle, Pencil, Plus } from 'lucide-react';
import type { Position, TaxMode } from '../../types/dashboard.ts';
import { formatPercent, formatSignedFixedPercent, toLocale } from '../../utils/format.ts';
import { Button } from '../common/Button.tsx';
import { Card } from '../common/Card.tsx';
import { InfoTip } from '../common/InfoTip.tsx';
import { StatusCard } from '../common/StatusCard.tsx';

const GRID_ROW_CLASS =
  'grid grid-cols-[minmax(160px,1.7fr)_72px_100px_112px_148px_36px] gap-x-3';

const PRICE_WARNINGS = [
  ['isPriceUnavailable', 'dashboard.priceUnavailable'],
  ['isPriceStale', 'dashboard.priceStale'],
  ['isCpiUnavailable', 'dashboard.bondCpiUnavailable'],
] as const;

type FxDecomposition = NonNullable<Position['fxDecomposition']>;

const FxMeta = ({ fx, nested }: { fx: FxDecomposition; nested?: boolean }) => {
  const { t, i18n } = useTranslation();
  const locale = toLocale(i18n.language);
  return (
    <div className={`${nested ? 'mt-0.5' : 'mt-1'} font-mono text-xs text-slate-400`}>
      {t('dashboard.market')} {formatSignedFixedPercent(fx.marketReturnPct, 1, true, locale)} · {t('dashboard.fx')}{' '}
      {formatSignedFixedPercent(fx.fxReturnPct, 1, true, locale)}
    </div>
  );
};

const ProfitCell = ({
  item,
}: {
  item: Pick<Position, 'isProfit' | 'profitFormatted' | 'profitPercentFormatted' | 'xirr'>;
}) => {
  const { t, i18n } = useTranslation();
  const locale = toLocale(i18n.language);
  const returnText =
    item.xirr != null
      ? `${item.profitPercentFormatted} · ${formatSignedFixedPercent(item.xirr * 100, 1, false, locale)} ${t('dashboard.annualizedReturn')}`
      : item.profitPercentFormatted;
  return (
    <div className="text-right font-mono text-xs">
      <span className={`font-semibold block ${item.isProfit ? 'text-emerald-400' : 'text-rose-400'}`}>
        {item.profitFormatted}
      </span>
      <span
        className={`text-xs block ${item.isProfit ? 'text-emerald-400/85' : 'text-rose-400/85'}`}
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
      aria-label={t('dashboard.editTransaction')}
    >
      <Pencil className="w-3.5 h-3.5" strokeWidth={1.6} />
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
  const { t, i18n } = useTranslation();
  const locale = toLocale(i18n.language);
  const subPositions = position.subPositions ?? [];
  const isExpandable = subPositions.length > (position.subPositionsType === 'bonds_yearly' ? 0 : 1);
  const singleTxId = !isExpandable && subPositions.length === 1 ? subPositions[0].transactionId : undefined;
  const priceWarning = PRICE_WARNINGS.find(([flag]) => position[flag])?.[1];
  const dotColor = position.type === 'BOND' ? 'bg-amber-400' : 'bg-emerald-400';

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
        className={`${GRID_ROW_CLASS} px-4 py-3 items-center transition-colors duration-150 ease-[var(--ease-ui)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-emerald-400/80 ${
          isExpandable ? 'cursor-pointer hover:bg-elevated/60 select-none' : ''
        }`}
      >
        <div>
          <div className="flex items-center gap-2">
            <span className={`w-2 h-2 rounded-full shrink-0 ${dotColor}`} aria-hidden="true" />
            <span className="font-semibold text-white text-xs">{position.ticker}</span>
          </div>
          <div className="pl-4">
            <span className="text-xs text-slate-400 block mt-0.5">
              {position.quantityFormatted} · {position.name}
            </span>
            {position.fxDecomposition && <FxMeta fx={position.fxDecomposition} />}
          </div>
        </div>

        <div className="text-right font-mono text-xs text-slate-200">
          {formatPercent(position.sharePercent, false, 1, locale)}
        </div>

        <div className="text-right font-mono text-xs text-slate-200 flex items-center justify-end gap-1">
          <span>{position.priceFormatted}</span>
          {priceWarning && (
            <InfoTip
              label={t(priceWarning)}
              align="right"
              buttonClassName="p-0.5 text-amber-400 hover:text-amber-300"
              icon={<AlertTriangle className="w-3.5 h-3.5 shrink-0" strokeWidth={1.6} />}
            >
              {t(priceWarning)}
            </InfoTip>
          )}
        </div>

        <div className="text-right font-mono font-semibold text-xs text-white">
          {position.valueFormatted}
        </div>

        <ProfitCell item={position} />

        <div className="w-8 flex items-center justify-center">
          {onEditTransaction && singleTxId ? (
            <EditButton onClick={() => onEditTransaction(singleTxId)} />
          ) : (
            isExpandable && (
              <ChevronDown
                className={`w-4 h-4 text-slate-400 group-hover:text-emerald-400 transition-transform duration-150 ${
                  isExpanded ? 'rotate-180 text-emerald-400' : ''
                }`}
                strokeWidth={1.6}
              />
            )
          )}
        </div>
      </div>

      {isExpandable && isExpanded && (
        <div className="bg-chrome/70 border-t border-b border-slate-800/90 border-l-2 border-l-emerald-500/60 py-3 px-4 space-y-2">
          <div className="text-xs text-slate-400">
            {position.subPositionsType === 'bonds_yearly'
              ? t('dashboard.bondsYearlySplit')
              : t('dashboard.equityLotsSplit')}
          </div>

          {subPositions.map((sub) => (
            <div
              key={sub.id}
              className={`${GRID_ROW_CLASS} py-1.5 items-center text-xs font-mono`}
            >
              <div className="pl-4">
                <span className="text-slate-100 font-medium block">{sub.name}</span>
                {sub.subName && (
                  <span className="text-slate-400 text-xs block">{sub.subName}</span>
                )}
                {sub.fxDecomposition && <FxMeta fx={sub.fxDecomposition} nested />}
              </div>

              <div className="text-right font-mono">
                {sub.sharePercent > 0 ? (
                  <>
                    <span className="text-xs text-slate-200 block">
                      {formatPercent(sub.sharePercent, false, 1, locale)}
                    </span>
                    {sub.shareNote && (
                      <span className="text-[11px] text-slate-400 block">{sub.shareNote}</span>
                    )}
                  </>
                ) : (
                  <span className="text-slate-500">—</span>
                )}
              </div>

              <div className="text-right font-mono text-slate-200 text-xs">
                {sub.priceFormatted}
              </div>

              <div className="text-right font-mono font-medium text-white text-xs">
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

const MobilePositionCard = ({
  position,
  isExpanded,
  onToggle,
  onEditTransaction,
}: PositionRowProps) => {
  const { t, i18n } = useTranslation();
  const locale = toLocale(i18n.language);
  const subPositions = position.subPositions ?? [];
  const isExpandable = subPositions.length > (position.subPositionsType === 'bonds_yearly' ? 0 : 1);
  const singleTxId = !isExpandable && subPositions.length === 1 ? subPositions[0].transactionId : undefined;
  const priceWarning = PRICE_WARNINGS.find(([flag]) => position[flag])?.[1];
  const dotColor = position.type === 'BOND' ? 'bg-amber-400' : 'bg-emerald-400';

  return (
    <div className="p-4 space-y-3">
      <div className="flex items-start justify-between gap-2">
        <div className="min-w-0">
          <div className="flex items-center gap-2">
            <span className={`w-2 h-2 rounded-full shrink-0 ${dotColor}`} aria-hidden="true" />
            <span className="font-semibold text-white text-sm">{position.ticker}</span>
            <span className="text-xs font-mono text-slate-400">
              {formatPercent(position.sharePercent, false, 1, locale)}
            </span>
          </div>
          <p className="text-xs text-slate-400 mt-1 break-words pl-4">
            {position.quantityFormatted} · {position.name}
          </p>
        </div>

        <div className="flex items-center gap-1 shrink-0">
          {onEditTransaction && singleTxId && (
            <EditButton onClick={() => onEditTransaction(singleTxId)} />
          )}
          {isExpandable && (
            <Button
              variant="icon"
              aria-expanded={isExpanded}
              aria-label={position.ticker}
              onClick={onToggle}
            >
              <ChevronDown
                className={`w-4 h-4 transition-transform duration-150 ${
                  isExpanded ? 'rotate-180 text-emerald-400' : ''
                }`}
                strokeWidth={1.6}
              />
            </Button>
          )}
        </div>
      </div>

      <div className="grid grid-cols-2 gap-3 pt-2 border-t border-slate-800/80 text-xs font-mono">
        <div>
          <span className="text-xs font-sans text-slate-400 block">{t('dashboard.value')}</span>
          <span className="font-semibold text-white">{position.valueFormatted}</span>
          <div className="text-xs text-slate-400 flex items-center gap-1 mt-0.5">
            <span>{position.priceFormatted}</span>
            {priceWarning && (
              <InfoTip
                label={t(priceWarning)}
                buttonClassName="p-0.5 text-amber-400 hover:text-amber-300"
                icon={<AlertTriangle className="w-3.5 h-3.5 shrink-0" strokeWidth={1.6} />}
              >
                {t(priceWarning)}
              </InfoTip>
            )}
          </div>
        </div>
        <ProfitCell item={position} />
      </div>

      {position.fxDecomposition && <FxMeta fx={position.fxDecomposition} />}

      {isExpandable && isExpanded && (
        <div className="bg-chrome/70 rounded-lg border border-slate-800/90 p-3 space-y-2.5 mt-2">
          <div className="text-xs text-slate-400">
            {position.subPositionsType === 'bonds_yearly'
              ? t('dashboard.bondsYearlySplit')
              : t('dashboard.equityLotsSplit')}
          </div>
          {subPositions.map((sub) => (
            <div
              key={sub.id}
              className="pt-2 border-t border-slate-800/70 first:border-t-0 first:pt-0 flex items-start justify-between gap-2 text-xs font-mono"
            >
              <div className="min-w-0">
                <span className="text-slate-100 font-medium block">{sub.name}</span>
                {sub.subName && <span className="text-slate-400 text-xs block">{sub.subName}</span>}
                <span className="text-slate-300 text-xs block mt-0.5">{sub.valueFormatted}</span>
                {sub.fxDecomposition && <FxMeta fx={sub.fxDecomposition} nested />}
              </div>
              <div className="flex items-start gap-1 shrink-0">
                <ProfitCell item={sub} />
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

  const taxLabel = t(taxMode === 'NETTO' ? 'dashboard.netShort' : 'dashboard.grossShort');

  const renderTableHeader = () => (
    <div className={`${GRID_ROW_CLASS} px-4 py-2.5 bg-chrome/70 border-b border-slate-800/90 text-xs font-medium text-slate-400`}>
      <div>{t('dashboard.assetType')}</div>
      <div className="text-right">{t('dashboard.sharePct')}</div>
      <div className="text-right">{t('dashboard.priceRate')}</div>
      <div className="text-right">{t('dashboard.value')}</div>
      <div className="text-right">
        {t('dashboard.profitReturn')}{' '}
        <span className="font-mono font-normal">({taxLabel})</span>
      </div>
      <div className="w-8" />
    </div>
  );

  return (
    <Card overflowHidden>
      {positions.length === 0 ? (
        <>
          <div className="hidden md:block overflow-x-auto">
            <div className="min-w-[680px]">{renderTableHeader()}</div>
          </div>
          <StatusCard
            title={t('dashboard.noPositionsMatch')}
            description={t('dashboard.noPositionsHelp')}
            className="border-0 rounded-none"
            action={
              onAddTransaction && (
                <Button variant="primary" onClick={onAddTransaction}>
                  <Plus className="w-4 h-4" strokeWidth={1.8} />
                  <span>{t('dashboard.addTransaction')}</span>
                </Button>
              )
            }
          />
        </>
      ) : (
        <>
          <div className="hidden md:block overflow-x-auto">
            <div className="min-w-[680px]">
              {renderTableHeader()}
              <div className="divide-y divide-slate-800/80">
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
            </div>
          </div>

          <div className="md:hidden divide-y divide-slate-800/80">
            {positions.map((pos) => (
              <MobilePositionCard
                key={pos.id}
                position={pos}
                isExpanded={expandedIds.has(pos.id)}
                onToggle={() => handleToggle(pos.id)}
                onEditTransaction={onEditTransaction}
              />
            ))}
          </div>
        </>
      )}
    </Card>
  );
};
