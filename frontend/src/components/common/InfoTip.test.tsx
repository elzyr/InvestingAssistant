import { fireEvent, render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { InfoTip } from './InfoTip.tsx'

function dispatchPointer(el: Element, type: 'pointerover' | 'pointerout', pointerType: string) {
  const event = new Event(type, { bubbles: true })
  Object.defineProperty(event, 'pointerType', { value: pointerType })
  fireEvent(el, event)
}

describe('InfoTip', () => {
  it('opens and closes on mouse pointer hover without breaking click toggle', () => {
    render(<InfoTip label="Help">Helpful tooltip</InfoTip>)
    const trigger = screen.getByRole('button', { name: 'Help' })
    const wrapper = trigger.parentElement!

    expect(screen.queryByRole('tooltip')).not.toBeInTheDocument()

    dispatchPointer(wrapper, 'pointerover', 'mouse')
    expect(screen.getByRole('tooltip')).toHaveTextContent('Helpful tooltip')

    dispatchPointer(wrapper, 'pointerout', 'mouse')
    expect(screen.queryByRole('tooltip')).not.toBeInTheDocument()
  })

  it('ignores non-mouse pointerover so touch tap opens cleanly on click', () => {
    render(<InfoTip label="Help">Helpful tooltip</InfoTip>)
    const trigger = screen.getByRole('button', { name: 'Help' })
    const wrapper = trigger.parentElement!

    dispatchPointer(wrapper, 'pointerover', 'touch')
    expect(screen.queryByRole('tooltip')).not.toBeInTheDocument()

    fireEvent.click(trigger)
    expect(screen.getByRole('tooltip')).toHaveTextContent('Helpful tooltip')

    fireEvent.click(trigger)
    expect(screen.queryByRole('tooltip')).not.toBeInTheDocument()
  })
})
