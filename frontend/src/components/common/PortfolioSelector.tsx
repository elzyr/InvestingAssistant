import React from 'react';
import { useTranslation } from 'react-i18next';
import { Select } from './FormFields.tsx';
import type { PortfolioResponse } from '../../types/portfolio.ts';

interface PortfolioSelectorProps {
  portfolios: PortfolioResponse[];
  activePortfolioId: string | null;
  onSelectPortfolio: (id: string) => void;
  ariaLabel?: string;
  showCurrency?: boolean;
  leadingIcon?: React.ReactNode;
  selectClassName?: string;
}

export const PortfolioSelector: React.FC<PortfolioSelectorProps> = ({
  portfolios,
  activePortfolioId,
  onSelectPortfolio,
  ariaLabel,
  showCurrency = false,
  leadingIcon,
  selectClassName = 'bg-card border-slate-700/60 h-9 text-xs font-mono font-medium text-slate-100 hover:border-slate-600 max-w-[230px]',
}) => {
  const { t } = useTranslation();

  return (
    <Select
      variant="compact"
      value={activePortfolioId || ''}
      onChange={(e) => onSelectPortfolio(e.target.value)}
      aria-label={ariaLabel ?? t('common.selectPortfolio')}
      leadingIcon={leadingIcon}
      className={selectClassName}
    >
      {portfolios.map((p) => (
        <option key={p.id} value={p.id} className="bg-panel text-slate-100">
          {showCurrency ? `${p.name} (${p.baseCurrency})` : p.name}
        </option>
      ))}
    </Select>
  );
};
