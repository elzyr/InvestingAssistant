import { fireEvent, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { mockApi } from '../../test/mockApi.ts'
import { renderWithProviders } from '../../test/renderWithProviders.tsx'
import { TransactionModal } from './TransactionModal.tsx'

describe('TransactionModal', () => {
  beforeEach(() => {
    mockApi({
      'GET /api/portfolios/p-1/transactions': () => [],
      'GET /api/instruments/bond-families': () => [],
      'GET /api/instruments/search': () => [],
    })
  })

  it('does not close when clicking outside the panel and shows unit price from total paid', async () => {
    const onClose = vi.fn()
    renderWithProviders(
      <TransactionModal isOpen onClose={onClose} portfolioId="p-1" defaultCurrency="PLN" />,
    )

    const dialog = screen.getByRole('dialog')
    await userEvent.click(dialog)
    expect(onClose).not.toHaveBeenCalled()

    const [qtyInput, totalInput] = screen.getAllByRole('spinbutton')
    fireEvent.change(qtyInput, { target: { value: '10' } })
    fireEvent.change(totalInput, { target: { value: '1000' } })
    expect(screen.getByText(/100\.00 PLN \/ unit/)).toBeInTheDocument()

    const cancelButtons = screen.getAllByRole('button', { name: 'Cancel' })
    await userEvent.click(cancelButtons[cancelButtons.length - 1])
    expect(onClose).toHaveBeenCalledTimes(1)
  })
})
