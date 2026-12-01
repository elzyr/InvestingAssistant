import { act, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { AxiosRequestConfig } from 'axios'
import { afterEach, describe, expect, it } from 'vitest'
import i18n from '../i18n/config.ts'
import { mockApi } from '../test/mockApi.ts'
import { renderWithProviders } from '../test/renderWithProviders.tsx'
import type {
  ExpenseAnalyticsResponse,
  ExpenseKpis,
  MonthlyTrendPoint,
  StatementSummaryResponse,
} from '../types/expense.types.ts'
import { ExpensesPage } from './ExpensesPage.tsx'

const kpis: ExpenseKpis = {
  totalIncome: 0,
  totalExpenses: 0,
  baseLivingExpenses: 0,
  oneOffOutliersTotal: 0,
  totalInvestmentsSavings: 0,
  totalInternalTransfers: 0,
  totalRefundsNetted: 0,
  netCashflow: 0,
  savingsRatePct: null,
  fixedCostsTotal: 0,
  variableCostsTotal: 0,
  fixedSharePct: 0,
  needsReviewCount: 0,
  fxDegradedCount: 0,
}

const trendPoint = (month: string): MonthlyTrendPoint => ({
  month,
  income: 1000,
  expenses: 400,
  investmentsSavings: 0,
  netCashflow: 600,
  transactionCount: 3,
  topCategory: null,
  topCategoryAmount: 0,
  savingsRatePct: null,
  momExpensesChangePct: null,
})

const analytics = (): ExpenseAnalyticsResponse => ({
  baseCurrency: 'PLN',
  periodStart: null,
  periodEnd: null,
  kpis,
  categoryBreakdown: [],
  topMerchants: [],
  monthlyTrend: [trendPoint('2026-03'), trendPoint('2026-04')],
  recurringCharges: [],
  outliers: [],
  insights: [],
  transactions: [],
})

const statement = {
  id: 's1',
  fileName: 'april.csv',
  format: 'CSV',
  bankProfile: 'MBANK',
  currency: 'PLN',
} as StatementSummaryResponse

function setup() {
  return mockApi({
    'GET /api/expenses/status': () => ({ baseCurrency: 'PLN', aiEnabled: false, supportedBankProfiles: [] }),
    'GET /api/expenses/statements': () => [statement],
    'GET /api/expenses/rules': () => [],
    'GET /api/expenses/analytics': analytics,
  })
}

const countOf = (calls: AxiosRequestConfig[], url: string) => calls.filter((c) => c.url === url).length
const scopedCalls = (calls: AxiosRequestConfig[]) =>
  calls.filter((c) => c.url === '/api/expenses/analytics' && c.params?.includeTransactions === true)

afterEach(async () => {
  await i18n.changeLanguage('en')
})

describe('ExpensesPage', () => {
  it('opens on the latest month and scopes the analytics request to it', async () => {
    const calls = setup()
    renderWithProviders(<ExpensesPage />)

    await screen.findByRole('button', { name: /Mar/ })

    await waitFor(() => expect(scopedCalls(calls)).toHaveLength(1))
    expect(scopedCalls(calls)[0].params).toMatchObject({ from: '2026-04-01', to: '2026-04-30', lang: 'en' })
  })

  it('serves a previously viewed month from the RTK Query cache', async () => {
    const calls = setup()
    renderWithProviders(<ExpensesPage />)
    const march = await screen.findByRole('button', { name: /Mar/ })
    await waitFor(() => expect(scopedCalls(calls)).toHaveLength(1))

    await userEvent.click(march)
    await waitFor(() => expect(scopedCalls(calls)).toHaveLength(2))
    expect(scopedCalls(calls)[1].params).toMatchObject({ from: '2026-03-01', to: '2026-03-31' })

    await userEvent.click(screen.getByRole('button', { name: /Apr/ }))
    await screen.findByRole('heading', { name: /April 2026/ })

    expect(scopedCalls(calls)).toHaveLength(2)
  })

  it('does not refetch metadata when the UI language changes', async () => {
    const calls = setup()
    renderWithProviders(<ExpensesPage />)
    await screen.findByRole('button', { name: /Mar/ })
    await waitFor(() => expect(scopedCalls(calls)).toHaveLength(1))

    await act(async () => {
      await i18n.changeLanguage('pl')
    })
    await waitFor(() => expect(scopedCalls(calls).at(-1)?.params?.lang).toBe('pl'))

    expect(countOf(calls, '/api/expenses/status')).toBe(1)
    expect(countOf(calls, '/api/expenses/statements')).toBe(1)
    expect(countOf(calls, '/api/expenses/rules')).toBe(1)
  })
})
