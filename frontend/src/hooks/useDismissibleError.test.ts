import { act, renderHook } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { useDismissibleError } from './useDismissibleError.ts'

describe('useDismissibleError', () => {
  it('hides a dismissed message until the error clears, then shows it again', () => {
    const { result, rerender } = renderHook(({ message }) => useDismissibleError(message), {
      initialProps: { message: 'boom' as string | null },
    })
    expect(result.current[0]).toBe('boom')

    act(() => result.current[1]())
    expect(result.current[0]).toBeNull()

    rerender({ message: null })
    rerender({ message: 'boom' })
    expect(result.current[0]).toBe('boom')
  })

  it('shows an identical message again when it comes from a new failure', () => {
    const first = { id: 1 }
    const { result, rerender } = renderHook(({ occurrence }) => useDismissibleError('boom', occurrence), {
      initialProps: { occurrence: first as unknown },
    })
    act(() => result.current[1]())
    expect(result.current[0]).toBeNull()

    rerender({ occurrence: { id: 2 } })
    expect(result.current[0]).toBe('boom')
  })
})
