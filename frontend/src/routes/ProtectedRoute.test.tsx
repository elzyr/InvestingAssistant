import { act, screen } from '@testing-library/react'
import { Route, Routes } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { loginThunk } from '../store/thunks/auth.thunk.ts'
import type { AuthState, UserProfileResponse } from '../types/auth.ts'
import { renderWithProviders } from '../test/renderWithProviders.tsx'
import { ProtectedRoute } from './ProtectedRoute.tsx'

const user: UserProfileResponse = {
  id: 'u1',
  email: 'a@b.pl',
  firstName: 'A',
  lastName: 'B',
  role: 'USER',
  baseCurrency: 'PLN',
  createdAt: '2026-01-01T00:00:00Z',
}

const authState = (overrides: Partial<AuthState>): AuthState => ({
  user: null,
  isAuthenticated: false,
  isInitialized: false,
  loading: false,
  error: null,
  ...overrides,
})

function renderRoute(auth: AuthState) {
  return renderWithProviders(
    <Routes>
      <Route path="/login" element={<div>login page</div>} />
      <Route element={<ProtectedRoute />}>
        <Route path="/" element={<div>secret</div>} />
      </Route>
    </Routes>,
    { preloadedState: { auth } },
  )
}

describe('ProtectedRoute', () => {
  it('shows a spinner and no content before auth is initialized', () => {
    renderRoute(authState({}))

    expect(screen.getByText('InvestingAssistant...')).toBeInTheDocument()
    expect(screen.queryByText('secret')).not.toBeInTheDocument()
    expect(screen.queryByText('login page')).not.toBeInTheDocument()
  })

  it('redirects to /login when initialized and unauthenticated', () => {
    renderRoute(authState({ isInitialized: true }))

    expect(screen.getByText('login page')).toBeInTheDocument()
  })

  it('renders the protected content when authenticated', () => {
    renderRoute(authState({ isInitialized: true, isAuthenticated: true, user }))

    expect(screen.getByText('secret')).toBeInTheDocument()
  })

  it('leaves the spinner as soon as a login completes before the session check', () => {
    const { store } = renderRoute(authState({}))

    act(() => {
      store.dispatch(loginThunk.fulfilled({ accessToken: 't', user }, 'req', { email: 'a@b.pl', password: 'x' }))
    })

    expect(screen.getByText('secret')).toBeInTheDocument()
    expect(screen.queryByText('InvestingAssistant...')).not.toBeInTheDocument()
  })
})
