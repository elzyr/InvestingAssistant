import { useRef } from 'react';
import { Plus, RefreshCw, FolderPlus, History, Download, Upload } from 'lucide-react';
import { useTranslation } from 'react-i18next';
import { PortfolioSelector } from '../common/PortfolioSelector.tsx';
import { Button } from '../common/Button.tsx';
import type { PortfolioResponse } from '../../types/portfolio.ts';
import type { TaxMode } from '../../types/dashboard.ts';

const TAX_MODES: { mode: TaxMode; titleKey: string; labelKey: string }[] = [
  { mode: 'NETTO', titleKey: 'dashboard.taxNettoTitle', labelKey: 'dashboard.net' },
  { mode: 'BRUTTO', titleKey: 'dashboard.taxBruttoTitle', labelKey: 'dashboard.gross' },
];

interface DashboardHeaderProps {
  positionCount: number;
  portfolios: PortfolioResponse[];
  activePortfolioId: string | null;
  loading: boolean;
  transferring: boolean;
  taxMode: TaxMode;
  onTaxModeChange: (mode: TaxMode) => void;
  onSelectPortfolio: (id: string) => void;
  onCreatePortfolio: () => void;
  onExportPortfolio: () => void;
  onImportPortfolio: (file: File) => void;
  onRefresh: () => void;
  onAddTransaction: () => void;
  onOpenTransactionHistory: () => void;
}

export const DashboardHeader = ({
  positionCount,
  portfolios,
  activePortfolioId,
  loading,
  transferring,
  taxMode,
  onTaxModeChange,
  onSelectPortfolio,
  onCreatePortfolio,
  onExportPortfolio,
  onImportPortfolio,
  onRefresh,
  onAddTransaction,
  onOpenTransactionHistory,
}: DashboardHeaderProps) => {
  const { t } = useTranslation();
  const fileInputRef = useRef<HTMLInputElement>(null);

  return (
    <div className="flex flex-col xl:flex-row xl:items-center justify-between gap-3 border-b border-zinc-800/80 pb-3.5">
      <div className="flex flex-wrap items-center gap-2.5 min-w-0">
        <h1 className="text-base font-bold text-white tracking-tight shrink-0">{t('dashboard.title')}</h1>

        <div className="flex items-center gap-1.5">
          {portfolios.length > 0 && (
            <>
              <PortfolioSelector
                portfolios={portfolios}
                activePortfolioId={activePortfolioId}
                onSelectPortfolio={onSelectPortfolio}
                showCurrency
              />

              <Button
                variant="icon"
                onClick={onCreatePortfolio}
                title={t('dashboard.createPortfolio')}
                aria-label={t('dashboard.createPortfolio')}
                className="rounded-lg bg-zinc-900 border border-zinc-700/80 hover:text-zinc-200"
              >
                <FolderPlus className="w-3.5 h-3.5" aria-hidden="true" />
              </Button>

              <Button
                variant="icon"
                onClick={onExportPortfolio}
                disabled={!activePortfolioId || transferring}
                title={t('dashboard.exportPortfolio')}
                aria-label={t('dashboard.exportPortfolio')}
                className="rounded-lg bg-zinc-900 border border-zinc-700/80 hover:text-zinc-200"
              >
                <Download className="w-3.5 h-3.5" aria-hidden="true" />
              </Button>
            </>
          )}

          <Button
            variant="icon"
            onClick={() => fileInputRef.current?.click()}
            disabled={transferring}
            title={t('dashboard.importPortfolio')}
            aria-label={t('dashboard.importPortfolio')}
            className="rounded-lg bg-zinc-900 border border-zinc-700/80 hover:text-zinc-200"
          >
            <Upload className="w-3.5 h-3.5" aria-hidden="true" />
          </Button>
          <input
            ref={fileInputRef}
            type="file"
            accept="application/json,.json"
            tabIndex={-1}
            aria-label={t('dashboard.importPortfolio')}
            className="sr-only"
            onChange={(e) => {
              const file = e.target.files?.[0];
              e.target.value = '';
              if (file) onImportPortfolio(file);
            }}
          />
        </div>

        <span className="text-xs font-mono font-medium text-zinc-300 bg-zinc-800/90 border border-zinc-700/60 px-2 py-0.5 rounded-md whitespace-nowrap">
          {t('dashboard.positionCount', { count: positionCount })}
        </span>

        <div className="flex items-center bg-zinc-900 border border-zinc-700/80 rounded-lg p-0.5 font-mono shrink-0">
          {TAX_MODES.map(({ mode, titleKey, labelKey }) => (
            <button
              key={mode}
              type="button"
              aria-pressed={taxMode === mode}
              onClick={() => onTaxModeChange(mode)}
              title={t(titleKey)}
              className={`px-2 py-0.5 rounded-md text-[11px] transition cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 whitespace-nowrap ${
                taxMode === mode
                  ? 'bg-emerald-400 text-zinc-950 font-bold shadow-xs'
                  : 'text-zinc-400 hover:text-zinc-200'
              }`}
            >
              {t(labelKey)}
            </button>
          ))}
        </div>
      </div>

      <div className="flex flex-wrap items-center gap-2 shrink-0">
        <Button
          variant="icon"
          onClick={onRefresh}
          disabled={loading}
          title={t('dashboard.refreshTitle')}
          aria-label={t('dashboard.refreshTitle')}
          className="rounded-lg bg-zinc-900 border border-zinc-700/80 text-zinc-300 hover:text-white"
        >
          <RefreshCw className={`w-3.5 h-3.5 ${loading ? 'animate-spin text-emerald-400' : ''}`} />
        </Button>

        <Button
          variant="secondary"
          onClick={onOpenTransactionHistory}
          disabled={!activePortfolioId}
          className="px-3 border-zinc-700/80 text-zinc-200 font-semibold tracking-tight whitespace-nowrap disabled:cursor-not-allowed"
          title={t('dashboard.transactionHistory')}
        >
          <History className="w-3.5 h-3.5 text-zinc-400 shrink-0" />
          <span>{t('dashboard.transactionHistory')}</span>
        </Button>

        <Button
          variant="primary"
          onClick={onAddTransaction}
          disabled={!activePortfolioId}
          className="font-bold tracking-tight shadow-md hover:shadow-emerald-500/20 disabled:hover:bg-emerald-400 whitespace-nowrap"
        >
          <Plus className="w-3.5 h-3.5 stroke-[2.5] shrink-0" />
          <span>{t('dashboard.transactionButton')}</span>
        </Button>
      </div>
    </div>
  );
};
