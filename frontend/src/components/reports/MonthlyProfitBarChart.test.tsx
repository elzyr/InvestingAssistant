import { render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { MonthlyProfitBarChart } from './MonthlyProfitBarChart.tsx'
import type { MonthlyReportRecord } from '../../types/reports.types.ts'

vi.mock('react-i18next', () => ({
  useTranslation: () => ({
    t: (key: string) => key,
    i18n: { language: 'en' },
  }),
}))

const makeRecord = (monthIndex: number, shortName: string, profitNetMom: number): MonthlyReportRecord => ({
  year: 2026,
  monthIndex,
  monthName: shortName,
  shortName,
  status: 'RECORDED',
  baseCurrency: 'PLN',
  investedTotal: 1000,
  portfolioValue: 1000 + profitNetMom,
  profitGross: profitNetMom,
  returnGrossPct: 0,
  profitNet: profitNetMom,
  profitNetMom,
  returnNetPct: 0,
  returnNetMomPct: 0,
  cpiInflation: null,
  realProfitPct: null,
  breakdown: [],
  positions: [],
})

describe('MonthlyProfitBarChart', () => {
  it('anchors positive bars above and negative bars below the 50% zero line inside the plot area', () => {
    render(
      <MonthlyProfitBarChart
        records={[
          makeRecord(1, 'Jan', 100),
          makeRecord(2, 'Feb', -50),
        ]}
        baseCurrency="PLN"
      />
    )

    const zeroLine = screen.getByTestId('zero-line')
    expect(zeroLine).toHaveClass('top-[4.75rem]')

    const janButton = screen.getByRole('button', { name: /Jan 2026/ })
    const janBar = janButton.querySelector('div.h-36 > div') as HTMLElement
    expect(janBar.style.bottom).toBe('50%')
    expect(janBar.style.top).toBe('')

    const febButton = screen.getByRole('button', { name: /Feb 2026/ })
    const febBar = febButton.querySelector('div.h-36 > div') as HTMLElement
    expect(febBar.style.top).toBe('50%')
    expect(febBar.style.bottom).toBe('')
  })
})
