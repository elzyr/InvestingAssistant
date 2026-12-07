import React, { useCallback, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { Check, Settings2, X } from 'lucide-react';
import type { EtfStatsDto } from '../../types/valuation.types.ts';
import { useDismissOnOutside } from '../../hooks/useDismissOnOutside.ts';
import { formatNumberWithSpaces } from '../../utils/format.ts';
import { Select } from '../common/FormFields.tsx';

const PRESET_CAGRS = [
  { value: 6.0, key: 'chart.conservativeCagr' },
  { value: 7.5, key: 'chart.balancedCagr' },
  { value: 8.5, key: 'chart.msciWorldCagr' },
  { value: 10.0, key: 'chart.sp500Cagr' },
  { value: 12.0, key: 'chart.dynamicCagr' },
] as const;

const EMPIRICAL_CAGR = '__EMPIRICAL__';

interface PortfolioChartControlsProps {
  baseCurrency: string;
  monthlyDca: number;
  onMonthlyDcaChange: (val: number) => void;
  dcaBondShare: number;
  onDcaBondShareChange: (val: number) => void;
  targetGoal: number | null;
  onTargetGoalChange: (goal: number | null) => void;
  etfReturnOverride: number | null;
  onExpectedEtfReturnChange: (val: number | null) => void;
  bondRollover: boolean;
  onBondRolloverChange: (val: boolean) => void;
  empiricalStats?: EtfStatsDto | null;
}

export const PortfolioChartControls: React.FC<PortfolioChartControlsProps> = ({
  baseCurrency,
  monthlyDca,
  onMonthlyDcaChange,
  dcaBondShare,
  onDcaBondShareChange,
  targetGoal,
  onTargetGoalChange,
  etfReturnOverride,
  onExpectedEtfReturnChange,
  bondRollover,
  onBondRolloverChange,
  empiricalStats,
}) => {
  const { t } = useTranslation();
  const [showAdvanced, setShowAdvanced] = useState(false);
  const advancedContainerRef = useRef<HTMLDivElement>(null);

  const closeAdvanced = useCallback(() => setShowAdvanced(false), []);
  useDismissOnOutside(advancedContainerRef, showAdvanced, closeAdvanced);

  const hasEmpiricalCagr = empiricalStats?.returnPct != null;
  const showCustomCagr =
    etfReturnOverride != null &&
    !PRESET_CAGRS.some((preset) => preset.value === etfReturnOverride);

  return (
    <div className="px-4 py-2.5 bg-chrome/70 border-b border-slate-800/90 text-xs font-mono flex flex-wrap items-center justify-between gap-3">
      <div className="flex flex-wrap items-center gap-3">
        <div className="flex items-center gap-1.5">
          <span className="text-slate-400 font-sans font-medium">{t('chart.contributionLabel')}</span>
          <div className="flex items-center h-8 rounded-lg border border-slate-700/60 bg-card focus-within:border-emerald-400 transition-colors duration-150">
            <input
              type="number"
              min="0"
              step="100"
              value={monthlyDca === 0 ? '' : monthlyDca}
              placeholder="0"
              aria-label={t('chart.contributionLabel')}
              onChange={(e) => onMonthlyDcaChange(Math.max(0, Number(e.target.value) || 0))}
              className="w-20 bg-transparent px-2 py-1 text-xs font-mono font-medium text-white text-right focus:outline-none [appearance:textfield] [&::-webkit-outer-spin-button]:appearance-none [&::-webkit-inner-spin-button]:appearance-none"
            />
            <span className="px-2 py-1 text-xs text-slate-400 border-l border-slate-800">
              {t('chart.perMonth', { currency: baseCurrency })}
            </span>
          </div>
        </div>

        <div className="flex items-center gap-1.5">
          <span className="text-slate-400 font-sans font-medium">{t('chart.allocationLabel')}</span>
          <div className="flex items-center gap-2 h-8 bg-card border border-slate-700/60 px-2.5 rounded-lg">
            <button
              type="button"
              onClick={() => onDcaBondShareChange(1)}
              title={t('chart.bonds100')}
              className="text-amber-400 hover:text-amber-300 transition-colors duration-150 font-medium text-xs text-right cursor-pointer whitespace-nowrap"
            >
              {t('chart.bondsPct', { pct: Math.round(dcaBondShare * 100) })}
            </button>
            <input
              type="range"
              min="0"
              max="100"
              step="5"
              aria-label={t('chart.allocationLabel')}
              value={Math.round((1 - dcaBondShare) * 100)}
              onChange={(e) => onDcaBondShareChange(Number(((100 - Number(e.target.value)) / 100).toFixed(2)))}
              className="range-slider w-16 sm:w-20 h-4"
            />
            <button
              type="button"
              onClick={() => onDcaBondShareChange(0)}
              title={t('chart.etf100')}
              className="text-emerald-400 hover:text-emerald-300 transition-colors duration-150 font-medium text-xs text-left cursor-pointer whitespace-nowrap"
            >
              ETF {Math.round((1 - dcaBondShare) * 100)}%
            </button>
          </div>
        </div>

        <div className="flex items-center h-8 rounded-lg border border-amber-500/35 bg-card focus-within:border-amber-400 transition-colors duration-150">
          <span className="pl-2.5 pr-1.5 text-xs text-amber-300 font-sans font-medium">
            {t('chart.targetLabel')}
          </span>
          <input
            type="text"
            inputMode="numeric"
            value={targetGoal != null ? formatNumberWithSpaces(targetGoal) : ''}
            aria-label={t('chart.targetLabel')}
            placeholder={t('chart.targetOptional')}
            onChange={(e) => {
              const digits = e.target.value.replace(/\D/g, '');
              const parsed = digits ? Number(digits) : 0;
              onTargetGoalChange(parsed > 0 ? parsed : null);
            }}
            className="w-24 bg-transparent px-1.5 py-1 text-xs font-mono font-medium text-white placeholder:text-slate-400 focus:outline-none"
          />
          <span className="px-2 py-1 text-xs text-slate-400 border-l border-slate-800">
            {baseCurrency}
          </span>
          {targetGoal != null && targetGoal > 0 && (
            <button
              type="button"
              onClick={() => onTargetGoalChange(null)}
              title={t('chart.removeTarget')}
              aria-label={t('chart.removeTarget')}
              className="px-1.5 py-1 text-slate-400 hover:text-white transition-colors duration-150 cursor-pointer"
            >
              <X className="w-3.5 h-3.5" strokeWidth={1.6} />
            </button>
          )}
        </div>

        <div className="flex items-center gap-1.5">
          <span className="text-slate-400 font-sans font-medium">{t('chart.etfCagrLabel')}</span>
          <Select
            variant="compact"
            aria-label={t('chart.etfCagrLabel')}
            value={etfReturnOverride ?? (hasEmpiricalCagr ? EMPIRICAL_CAGR : '')}
            onChange={(e) =>
              onExpectedEtfReturnChange(
                e.target.value === '' || e.target.value === EMPIRICAL_CAGR
                  ? null
                  : Number(e.target.value)
              )
            }
            className="h-8 bg-card border-slate-700/60 text-emerald-400 font-semibold text-xs pr-7 w-auto"
          >
            {etfReturnOverride == null && !hasEmpiricalCagr && (
              <option value="" className="bg-panel text-slate-400">
                —
              </option>
            )}
            {hasEmpiricalCagr && empiricalStats?.returnPct != null && (
              <option
                value={EMPIRICAL_CAGR}
                className="bg-panel text-slate-100"
              >
                {empiricalStats.returnPct.toFixed(1)}% ({t('chart.portfolioCagr')})
              </option>
            )}
            {showCustomCagr && (
              <option value={etfReturnOverride} className="bg-panel text-slate-100">
                {etfReturnOverride.toFixed(1)}% ({t('chart.customCagr')})
              </option>
            )}
            {PRESET_CAGRS.map((preset) => (
              <option key={preset.value} value={preset.value} className="bg-panel text-slate-100">
                {preset.value.toFixed(1)}% ({t(preset.key)})
              </option>
            ))}
          </Select>
        </div>

        {empiricalStats && (
          <div className="text-xs text-slate-400 font-mono flex items-center gap-1.5">
            {empiricalStats.terPct != null && (
              <span>TER {empiricalStats.terPct.toFixed(2)}%</span>
            )}
            {empiricalStats.terPct != null && empiricalStats.volatilityPct != null && <span>·</span>}
            {empiricalStats.volatilityPct != null && (
              <span>σ {empiricalStats.volatilityPct.toFixed(1)}%</span>
            )}
          </div>
        )}
      </div>

      <div ref={advancedContainerRef} className="relative">
        <button
          type="button"
          onClick={() => setShowAdvanced(!showAdvanced)}
          className={`h-8 px-2.5 rounded-lg border text-xs flex items-center gap-1.5 transition-colors duration-150 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80 ${
            showAdvanced
              ? 'bg-elevated border-slate-600 text-white'
              : 'bg-card border-slate-700/60 text-slate-300 hover:text-white'
          }`}
          title={t('chart.advancedTooltip')}
          aria-expanded={showAdvanced}
        >
          <Settings2 className="w-3.5 h-3.5" strokeWidth={1.6} />
          <span className="font-sans">{t('chart.advancedAssumptions')}</span>
        </button>

        {showAdvanced && (
          <div className="absolute right-0 top-full mt-1.5 z-40 bg-chrome border border-slate-700/80 rounded-xl p-3.5 shadow-xl text-xs min-w-[260px]">
            <span className="text-xs text-slate-300 font-medium block mb-2.5">
              {t('chart.advancedOptions')}
            </span>
            <label className="flex items-center gap-2 cursor-pointer">
              <input
                type="checkbox"
                checked={bondRollover}
                onChange={(e) => onBondRolloverChange(e.target.checked)}
                className="sr-only peer"
              />
              <div
                className={`w-4 h-4 rounded border flex items-center justify-center transition-colors duration-150 peer-focus-visible:ring-2 peer-focus-visible:ring-emerald-400 ${
                  bondRollover
                    ? 'bg-emerald-500 border-emerald-400 text-slate-950'
                    : 'bg-card border-slate-600'
                }`}
              >
                {bondRollover && <Check className="w-3 h-3" strokeWidth={2.5} />}
              </div>
              <span className="text-xs text-slate-100">{t('chart.bondRolloverLabel')}</span>
            </label>
            <p className="text-xs text-slate-400 mt-1.5 leading-relaxed">
              {t('chart.bondRolloverHelp')}
            </p>
          </div>
        )}
      </div>
    </div>
  );
};
