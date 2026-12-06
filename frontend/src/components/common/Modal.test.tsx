import { fireEvent, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { ConfirmModal } from './ConfirmModal.tsx'
import { Modal } from './Modal.tsx'

const cancel = (el: HTMLElement) => fireEvent(el, new Event('cancel', { cancelable: true }))

describe('Modal', () => {
  it('opens as a modal dialog and closes on cancel (Escape)', () => {
    const onClose = vi.fn()
    render(
      <Modal isOpen onClose={onClose} title="Edit">
        <button>First</button>
      </Modal>,
    )

    const dialog = screen.getByRole('dialog', { name: 'Edit' })
    expect(dialog).toHaveAttribute('open')
    cancel(dialog)
    expect(onClose).toHaveBeenCalledTimes(1)
  })

  it('closes on backdrop click but not on panel click', async () => {
    const onClose = vi.fn()
    render(
      <Modal isOpen onClose={onClose} title="Edit">
        <p>body</p>
      </Modal>,
    )

    await userEvent.click(screen.getByText('body'))
    expect(onClose).not.toHaveBeenCalled()
    await userEvent.click(screen.getByRole('dialog'))
    expect(onClose).toHaveBeenCalledTimes(1)
  })

  it('does not close on backdrop click when closeOnBackdropClick is false', async () => {
    const onClose = vi.fn()
    render(
      <Modal isOpen onClose={onClose} closeOnBackdropClick={false} title="Edit">
        <p>body</p>
      </Modal>,
    )

    const dialog = screen.getByRole('dialog')
    await userEvent.click(dialog)
    expect(onClose).not.toHaveBeenCalled()

    cancel(dialog)
    expect(onClose).toHaveBeenCalledTimes(1)
  })

  it('restores focus to the previously focused element on close', () => {
    const tree = (open: boolean) => (
      <>
        <button>Opener</button>
        <Modal isOpen={open} onClose={() => {}} title="Focus">
          <p>body</p>
        </Modal>
      </>
    )
    const { rerender } = render(tree(false))
    const opener = screen.getByRole('button', { name: 'Opener' })
    opener.focus()

    rerender(tree(true))
    expect(opener).not.toHaveFocus()
    rerender(tree(false))
    expect(opener).toHaveFocus()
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

    cancel(screen.getByRole('dialog', { name: 'Confirm' }))

    expect(onCancel).toHaveBeenCalledTimes(1)
    expect(onOuterClose).not.toHaveBeenCalled()
  })
})
