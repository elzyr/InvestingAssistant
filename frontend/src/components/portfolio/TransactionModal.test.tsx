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
      'GET /api/instruments': () => [],
    })
  })

  it('does not close when clicking outside, shows unit price, and confirms discarding dirty changes', async () => {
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
    expect(onClose).not.toHaveBeenCalled()

    await userEvent.click(screen.getByRole('button', { name: 'Discard' }))
    expect(onClose).toHaveBeenCalledTimes(1)
  })

  it('closes immediately when form is pristine and validates required bond series before submitting', async () => {
    const onClose = vi.fn()
    renderWithProviders(
      <TransactionModal
        isOpen
        onClose={onClose}
        portfolioId="p-1"
        defaultCurrency="PLN"
        instrument={{
          id: 'bond-1',
          symbol: 'PL_BOND',
          name: 'Polska obligacja skarbowa',
          type: 'BOND',
          currency: 'PLN',
        }}
      />,
    )

    expect(screen.queryByText(/\(optional\)/i)).not.toBeInTheDocument()
    const rateInput = screen.getByPlaceholderText('6.50')
    fireEvent.change(rateInput, { target: { value: '6.5' } })
    await userEvent.click(screen.getByRole('button', { name: 'Add bond' }))
    expect(screen.getByRole('alert')).toHaveTextContent(/series/i)

    await userEvent.click(screen.getAllByRole('button', { name: 'Cancel' })[1])
    await userEvent.click(screen.getByRole('button', { name: 'Discard' }))
    expect(onClose).toHaveBeenCalledTimes(1)
  })
})
