import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import type { EtfStatsDto } from '../../types/valuation.types.ts'
import { PortfolioChartControls } from './PortfolioChartControls.tsx'

const stats: EtfStatsDto = { returnPct: 7.12, terPct: 0.2, volatilityPct: 15 }

function renderControls(overrides: Partial<React.ComponentProps<typeof PortfolioChartControls>> = {}) {
  const props: React.ComponentProps<typeof PortfolioChartControls> = {
    baseCurrency: 'PLN',
    monthlyDca: 500,
    onMonthlyDcaChange: vi.fn(),
    dcaBondShare: 0.2,
    onDcaBondShareChange: vi.fn(),
    targetGoal: null,
    onTargetGoalChange: vi.fn(),
    etfReturnOverride: 8.5,
    onExpectedEtfReturnChange: vi.fn(),
    bondRollover: false,
    onBondRolloverChange: vi.fn(),
    empiricalStats: stats,
    ...overrides,
  }
  render(<PortfolioChartControls {...props} />)
  return props
}

describe('PortfolioChartControls', () => {
  it('resets the ETF CAGR override to null when the portfolio option is chosen', async () => {
    const props = renderControls()

    await userEvent.selectOptions(screen.getByRole('combobox'), '7.1% (Portfolio)')

    expect(props.onExpectedEtfReturnChange).toHaveBeenCalledWith(null)
  })

  it('passes a preset CAGR as a number', async () => {
    const props = renderControls({ etfReturnOverride: null })

    await userEvent.selectOptions(screen.getByRole('combobox'), '12.0% (Dynamic)')

    expect(props.onExpectedEtfReturnChange).toHaveBeenCalledWith(12)
  })

  it('closes the advanced panel on Escape', async () => {
    renderControls()

    await userEvent.click(screen.getByTitle('Advanced simulation options'))
    expect(screen.getByRole('checkbox')).toBeInTheDocument()

    await userEvent.keyboard('{Escape}')
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument()
  })

  it('clears the target goal', async () => {
    const props = renderControls({ targetGoal: 100000 })

    await userEvent.click(screen.getByRole('button', { name: 'Remove target' }))

    expect(props.onTargetGoalChange).toHaveBeenCalledWith(null)
  })
})
