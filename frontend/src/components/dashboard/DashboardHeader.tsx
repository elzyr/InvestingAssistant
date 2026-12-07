import { Plus, RefreshCw, History } from 'lucide-react';
import { useTranslation } from 'react-i18next';
import { PortfolioSelector } from '../common/PortfolioSelector.tsx';
import { Button } from '../common/Button.tsx';
import { PageHeader } from '../common/PageHeader.tsx';
import { SegmentedControl } from '../common/SegmentedControl.tsx';
import { PortfolioActionsMenu } from './PortfolioActionsMenu.tsx';
import type { PortfolioResponse } from '../../types/portfolio.ts';
import type { TaxMode } from '../../types/dashboard.ts';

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

  return (
    <PageHeader
      title={t('dashboard.title')}
      meta={
        <span className="text-xs font-mono text-slate-400 whitespace-nowrap">
          {t('dashboard.positionCount', { count: positionCount })}
        </span>
      }
      actions={
        <>
          <div className="flex items-center gap-1.5">
            {portfolios.length > 0 && (
              <PortfolioSelector
                portfolios={portfolios}
                activePortfolioId={activePortfolioId}
                onSelectPortfolio={onSelectPortfolio}
                showCurrency
              />
            )}

            <PortfolioActionsMenu
              hasPortfolios={portfolios.length > 0}
              canExport={Boolean(activePortfolioId)}
              transferring={transferring}
              onCreatePortfolio={onCreatePortfolio}
              onExportPortfolio={onExportPortfolio}
              onImportPortfolio={onImportPortfolio}
            />
          </div>

          <SegmentedControl
            value={taxMode}
            onChange={onTaxModeChange}
            tone="emerald"
            size="sm"
            className="h-9 items-center"
            options={[
              { value: 'NETTO', label: t('dashboard.net'), title: t('dashboard.taxNettoTitle') },
              { value: 'BRUTTO', label: t('dashboard.gross'), title: t('dashboard.taxBruttoTitle') },
            ]}
          />

          <Button
            variant="icon"
            onClick={onRefresh}
            disabled={loading}
            title={t('dashboard.refreshTitle')}
            aria-label={t('dashboard.refreshTitle')}
            className="h-9 w-9 bg-card border border-slate-700/60 text-slate-300 hover:text-white"
          >
            <RefreshCw
              className={`w-4 h-4 ${loading ? 'animate-spin text-emerald-400' : ''}`}
              strokeWidth={1.6}
            />
          </Button>

          <Button
            variant="secondary"
            onClick={onOpenTransactionHistory}
            disabled={!activePortfolioId}
            className="whitespace-nowrap disabled:cursor-not-allowed"
            title={t('dashboard.transactionHistory')}
          >
            <History className="w-4 h-4 text-slate-400 shrink-0" strokeWidth={1.6} />
            <span>{t('dashboard.transactionHistory')}</span>
          </Button>

          <Button
            variant="primary"
            onClick={onAddTransaction}
            disabled={!activePortfolioId}
            className="whitespace-nowrap"
          >
            <Plus className="w-4 h-4 shrink-0" strokeWidth={1.8} />
            <span>{t('dashboard.transactionButton')}</span>
          </Button>
        </>
      }
    />
  );
};
