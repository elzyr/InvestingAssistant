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
  selectClassName = 'bg-zinc-900 border-zinc-700/80 py-1.5 text-xs font-mono font-medium text-zinc-200 hover:border-zinc-600 max-w-[230px]',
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
        <option key={p.id} value={p.id} className="bg-zinc-900 text-zinc-200">
          {showCurrency ? `${p.name} (${p.baseCurrency})` : p.name}
        </option>
      ))}
    </Select>
  );
};
