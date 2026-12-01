import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { mockApi } from '../../test/mockApi.ts'
import { renderWithProviders } from '../../test/renderWithProviders.tsx'
import type {
  CommitStatementRequest,
  ExpenseStatusResponse,
  PreviewTransactionItem,
  StatementPreviewResponse,
} from '../../types/expense.types.ts'
import { StatementUploadModal } from './StatementUploadModal.tsx'

const status = {
  aiEnabled: false,
  aiProvider: '',
  aiModel: '',
  baseCurrency: 'PLN',
  supportedBankProfiles: ['AUTO', 'MBANK'],
} as ExpenseStatusResponse

const row = (id: string, overrides: Partial<PreviewTransactionItem>): PreviewTransactionItem => ({
  id,
  txDate: '2026-04-10',
  bookingDate: '2026-04-10',
  rawDescription: `card payment ${id}`,
  merchantKey: id,
  merchantDisplay: `Shop ${id}`,
  phraseKey: null,
  intermediary: false,
  amount: -50,
  currency: 'PLN',
  baseAmount: -50,
  baseCurrency: 'PLN',
  fxRate: 1,
  fxDegraded: false,
  flowKind: 'EXPENSE',
  category: 'GROCERIES',
  classificationSource: 'RULE_ENGINE',
  confidence: 0.9,
  needsReview: false,
  duplicate: false,
  fingerprint: `fp-${id}`,
  ...overrides,
})

const preview = {
  fileName: 'april.csv',
  fileHashSha256: 'hash',
  alreadyUploadedFile: false,
  format: 'CSV',
  detectedBankProfile: 'MBANK',
  currency: 'PLN',
  baseCurrency: 'PLN',
  periodStart: '2026-04-01',
  periodEnd: '2026-04-30',
  reconciliation: {
    status: 'VERIFIED',
    openingBalance: 0,
    closingBalance: 0,
    calculatedInflows: 0,
    calculatedOutflows: 0,
    discrepancy: 0,
  },
  aiUsed: false,
  aiWarning: null,
  fxDegradedCount: 0,
  warnings: [],
  duplicateCount: 0,
  needsReviewCount: 1,
  transactions: [row('a', { needsReview: true }), row('b', {})],
} as StatementPreviewResponse

describe('StatementUploadModal', () => {
  it('uploads, previews, edits a row category and commits the override', async () => {
    const committed: CommitStatementRequest[] = []
    mockApi({
      'POST /api/expenses/statements/preview': () => preview,
      'POST /api/expenses/statements/commit': (config) => {
        committed.push(config.data as CommitStatementRequest)
        return { id: 's1' }
      },
    })
    const onCommitted = vi.fn()
    const onClose = vi.fn()
    renderWithProviders(
      <StatementUploadModal isOpen onClose={onClose} status={status} onCommitted={onCommitted} />,
    )

    const file = new File(['date;amount'], 'april.csv', { type: 'text/csv' })
    await userEvent.upload(document.querySelector('input[type="file"]') as HTMLInputElement, file)
    await userEvent.click(screen.getByRole('button', { name: 'Analyze preview' }))

    expect(await screen.findByText('Shop a')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Needs review (1)' })).toHaveAttribute('aria-pressed', 'true')

    await userEvent.selectOptions(screen.getByRole('combobox', { name: /Category: Shop a/ }), 'DINING')
    await userEvent.click(screen.getByRole('button', { name: 'Save 2 new transactions' }))

    await waitFor(() => expect(onCommitted).toHaveBeenCalledWith('2026-04'))
    expect(onClose).toHaveBeenCalled()
    const edited = committed[0].transactions.find((tx) => tx.fingerprint === 'fp-a')
    const untouched = committed[0].transactions.find((tx) => tx.fingerprint === 'fp-b')
    expect(edited).toMatchObject({ category: 'DINING', classificationSource: 'USER_OVERRIDE', confidence: 1 })
    expect(untouched).toMatchObject({ category: 'GROCERIES', classificationSource: 'RULE_ENGINE' })
  })

  it('shows the server error and stays on the file step when preview fails', async () => {
    mockApi({ 'POST /api/expenses/statements/preview': () => new Error('boom') })
    renderWithProviders(<StatementUploadModal isOpen onClose={() => {}} status={status} onCommitted={() => {}} />)

    await userEvent.upload(
      document.querySelector('input[type="file"]') as HTMLInputElement,
      new File(['x'], 'bad.csv', { type: 'text/csv' }),
    )
    await userEvent.click(screen.getByRole('button', { name: 'Analyze preview' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Failed to analyze statement file.')
    expect(screen.getByRole('button', { name: 'Analyze preview' })).toBeInTheDocument()
  })
})
