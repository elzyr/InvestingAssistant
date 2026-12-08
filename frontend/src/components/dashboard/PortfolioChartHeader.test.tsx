import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import type { ChartPoint, ProjectionConfig } from '../../types/dashboard.ts';
import { PortfolioChartHeader } from './PortfolioChartHeader.tsx';
import type { PortfolioChartState } from './usePortfolioChart.ts';

const samplePoint: ChartPoint = {
  timestamp: 1767225600,
  dateLabel: '2026-01-01',
  valuation: 10000,
  cost: 9000,
  profit: 1000,
  returnPct: 11.11,
};

function renderHeader(
  isProjectionActive = false,
  horizon: ProjectionConfig['horizon'] = isProjectionActive ? '5Y' : 'OFF'
) {
  const onHorizonChange = vi.fn();
  const projection: ProjectionConfig = {
    horizon,
    onHorizonChange,
    inflationAdjustMode: 'NOMINAL',
    onInflationAdjustModeChange: vi.fn(),
    monthlyDca: 500,
    onMonthlyDcaChange: vi.fn(),
    dcaBondShare: 0.2,
    onDcaBondShareChange: vi.fn(),
    targetGoal: null,
    onTargetGoalChange: vi.fn(),
    etfReturnOverride: null,
    onExpectedEtfReturnChange: vi.fn(),
    bondRollover: false,
    onBondRolloverChange: vi.fn(),
    empiricalStats: { returnPct: 7.5, terPct: 0.2, volatilityPct: 14 },
  };
  const chart = {
    isProjectionActive,
    goalProb: undefined,
    latestHistoricalPoint: samplePoint,
  } as unknown as PortfolioChartState;

  render(
    <PortfolioChartHeader
      baseCurrency="PLN"
      taxMode="NETTO"
      metricMode="PLN"
      onMetricModeChange={vi.fn()}
      timeframe="YTD"
      onTimeframeChange={vi.fn()}
      projection={projection}
      chart={chart}
      showAttribution={false}
      onToggleAttribution={vi.fn()}
      onFitContent={vi.fn()}
    />
  );

  return { onHorizonChange };
}

describe('PortfolioChartHeader', () => {
  it('toggles projection horizon when clicking a horizon button', async () => {
    const { onHorizonChange } = renderHeader(false);

    await userEvent.click(screen.getByRole('button', { name: '+5Y' }));

    expect(onHorizonChange).toHaveBeenCalledWith('5Y');
  });

  it('keeps inflation controls separate from the timeframe and projection group when active', () => {
    renderHeader(true, '5Y');

    const nominalBtn = screen.getByRole('button', { name: 'Nominal' });
    const projectionBtn = screen.getByRole('button', { name: '+5Y' });

    expect(nominalBtn).toBeInTheDocument();
    expect(projectionBtn).toHaveAttribute('aria-pressed', 'true');
    expect(nominalBtn.closest('[role="group"]')?.parentElement).not.toBe(
      projectionBtn.closest('[role="group"]')?.parentElement
    );
  });
});
