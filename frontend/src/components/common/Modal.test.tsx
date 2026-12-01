import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { ConfirmModal } from './ConfirmModal.tsx'
import { Modal } from './Modal.tsx'

describe('Modal', () => {
  it('renders an accessible dialog and closes on Escape', async () => {
    const onClose = vi.fn()
    render(
      <Modal isOpen onClose={onClose} title="Edit">
        <button>First</button>
      </Modal>,
    )

    expect(screen.getByRole('dialog', { name: 'Edit' })).toBeInTheDocument()
    await userEvent.keyboard('{Escape}')
    expect(onClose).toHaveBeenCalledTimes(1)
  })

  it('traps focus inside the panel in both directions', async () => {
    render(
      <Modal isOpen onClose={() => {}} title="Trap">
        <button>First</button>
        <button>Last</button>
      </Modal>,
    )
    const close = screen.getByRole('button', { name: 'Close' })
    const last = screen.getByRole('button', { name: 'Last' })

    last.focus()
    await userEvent.tab()
    expect(close).toHaveFocus()

    await userEvent.tab({ shift: true })
    expect(last).toHaveFocus()
  })

  it('keeps the page scroll locked until the last stacked modal closes', () => {
    document.body.style.overflow = 'auto'
    const tree = (outerOpen: boolean, innerOpen: boolean) => (
      <>
        <Modal isOpen={outerOpen} onClose={() => {}} title="Outer">
          <p>outer</p>
        </Modal>
        <Modal isOpen={innerOpen} onClose={() => {}} title="Inner">
          <p>inner</p>
        </Modal>
      </>
    )
    const { rerender } = render(tree(true, false))
    rerender(tree(true, true))

    rerender(tree(false, true))
    expect(document.body.style.overflow).toBe('hidden')

    rerender(tree(false, false))
    expect(document.body.style.overflow).toBe('auto')
    document.body.style.overflow = ''
  })

  it('renders nothing when closed', () => {
    render(
      <Modal isOpen={false} onClose={() => {}} title="Hidden">
        <p>body</p>
      </Modal>,
    )

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })
})

describe('ConfirmModal', () => {
  it('confirms and cancels through its buttons', async () => {
    const onConfirm = vi.fn()
    const onCancel = vi.fn()
    render(<ConfirmModal isOpen message="Really delete?" onConfirm={onConfirm} onCancel={onCancel} />)

    expect(screen.getByText('Really delete?')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Cancel' })).toHaveFocus()

    await userEvent.click(screen.getByRole('button', { name: 'Delete' }))
    expect(onConfirm).toHaveBeenCalledTimes(1)

    await userEvent.click(screen.getByRole('button', { name: 'Cancel' }))
    expect(onCancel).toHaveBeenCalledTimes(1)
  })

  it('handles Escape only in the topmost modal when stacked', async () => {
    const onOuterClose = vi.fn()
    const onCancel = vi.fn()
    const tree = (confirmOpen: boolean) => (
      <Modal isOpen onClose={onOuterClose} title="Outer">
        <ConfirmModal isOpen={confirmOpen} message="Sure?" onConfirm={() => {}} onCancel={onCancel} />
      </Modal>
    )
    const { rerender } = render(tree(false))
    rerender(tree(true))

    await userEvent.keyboard('{Escape}')

    expect(onCancel).toHaveBeenCalledTimes(1)
    expect(onOuterClose).not.toHaveBeenCalled()
  })
})
