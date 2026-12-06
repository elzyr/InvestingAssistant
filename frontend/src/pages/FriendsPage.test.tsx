import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AxiosError, AxiosHeaders } from 'axios'
import { describe, expect, it } from 'vitest'
import { mockApi } from '../test/mockApi.ts'
import { renderWithProviders } from '../test/renderWithProviders.tsx'
import { FriendsPage } from './FriendsPage.tsx'

const portfolios = [
  { id: 'p-1', name: 'Core PLN', baseCurrency: 'PLN', userId: 'u-self', createdAt: '2026-01-01T00:00:00Z' },
]

const baseOverview = {
  myFriendCode: 'SELF2345',
  myLeaderboardPortfolioId: 'p-1',
  friends: [
    { friendshipId: 'f-1', userId: 'u-1', displayName: 'Anna Nowak', sharingPortfolio: true },
    { friendshipId: 'f-hidden', userId: 'u-hidden', displayName: 'Ukryty Marek', sharingPortfolio: false },
  ],
  incomingRequests: [
    { friendshipId: 'req-in-1', userId: 'u-in', displayName: 'Piotr Zielinski', createdAt: '2026-04-14T10:00:00' },
  ],
  outgoingRequests: [
    { friendshipId: 'req-out-1', userId: 'u-out', displayName: 'Kasia Wisniewska', createdAt: '2026-04-14T11:00:00' },
  ],
}

const rankedLeaderboard = {
  timeframe: 'YTD',
  targetCurrency: 'PLN',
  snapshotDate: '2026-04-15',
  mySelectedPortfolioId: 'p-1',
  entries: [
    {
      rank: 1,
      userId: 'u-1',
      displayName: 'Anna Nowak',
      self: false,
      twrPct: 12.5,
      portfolioStartDate: '2026-01-01',
      partialPeriod: false,
      status: 'RANKED',
    },
    {
      rank: 1,
      userId: 'u-self',
      displayName: 'Jan Kowalski',
      self: true,
      twrPct: 12.5,
      portfolioStartDate: '2026-04-15',
      partialPeriod: true,
      status: 'RANKED',
    },
    {
      rank: 3,
      userId: 'u-2',
      displayName: 'Tomek Lis',
      self: false,
      twrPct: 8.0,
      portfolioStartDate: '2026-01-01',
      partialPeriod: false,
      status: 'RANKED',
    },
    {
      rank: null,
      userId: 'u-empty',
      displayName: 'Pusty Portfel',
      self: false,
      twrPct: null,
      portfolioStartDate: null,
      partialPeriod: false,
      status: 'EMPTY',
    },
  ],
}

describe('FriendsPage', () => {
  it('renders competition-ranked leaderboard, badges, snapshot date, and hides non-sharing friends from table', async () => {
    mockApi({
      'GET /api/friends/leaderboard': () => rankedLeaderboard,
      'GET /api/friends': () => baseOverview,
      'GET /api/portfolios': () => portfolios,
    })

    renderWithProviders(<FriendsPage />)

    const table = await screen.findByRole('table')
    expect(within(table).getByText('Anna Nowak')).toBeInTheDocument()
    expect(within(table).getByText('Jan Kowalski')).toBeInTheDocument()
    expect(within(table).getByText('Tomek Lis')).toBeInTheDocument()
    expect(within(table).getByText('Pusty Portfel')).toBeInTheDocument()
    expect(within(table).queryByText('Ukryty Marek')).not.toBeInTheDocument()
    expect(within(table).getAllByText(/\+12\.50%/)).toHaveLength(2)
    expect(within(table).getByText(/\+8\.00%/)).toBeInTheDocument()
    expect(within(table).getByText(/Apr 15/)).toBeInTheDocument()
    expect(screen.getByText(/Apr 15, 2026/)).toBeInTheDocument()
    expect(screen.getByText('SELF2345')).toBeInTheDocument()
  })

  it('shows opt-in banner when mySelectedPortfolioId is null while ranking friends normally', async () => {
    mockApi({
      'GET /api/friends/leaderboard': () => ({
        timeframe: 'YTD',
        targetCurrency: 'PLN',
        snapshotDate: '2026-04-15',
        mySelectedPortfolioId: null,
        entries: [rankedLeaderboard.entries[0]],
      }),
      'GET /api/friends': () => ({ ...baseOverview, myLeaderboardPortfolioId: null }),
      'GET /api/portfolios': () => portfolios,
    })

    renderWithProviders(<FriendsPage />)

    const table = await screen.findByRole('table')
    expect(within(table).getByText('Anna Nowak')).toBeInTheDocument()
    expect(within(table).queryByText('Jan Kowalski')).not.toBeInTheDocument()
    expect(screen.getByRole('status')).toBeInTheDocument()
  })

  it('switches timeframe, updates shared portfolio, and handles friend code submission and errors', async () => {
    const calls = mockApi({
      'GET /api/friends/leaderboard': (cfg) => ({
        ...rankedLeaderboard,
        timeframe: cfg.params?.timeframe ?? 'YTD',
      }),
      'GET /api/friends': () => baseOverview,
      'GET /api/portfolios': () => portfolios,
      'PUT /api/friends/settings/portfolio': (cfg) => ({ portfolioId: cfg.data.portfolioId }),
      'POST /api/friends/code/regenerate': () => ({ friendCode: 'NEWC9876' }),
      'POST /api/friends/requests': (cfg) => {
        if (cfg.data.friendCode === 'BAD00000') {
          return new AxiosError(
            'Not Found',
            'ERR_BAD_REQUEST',
            { ...cfg, headers: new AxiosHeaders() },
            null,
            {
              status: 404,
              statusText: 'Not Found',
              headers: {},
              config: { headers: new AxiosHeaders() },
              data: { message: 'Invalid friend code' },
            },
          )
        }
        return { friendshipId: 'req-new', status: 'PENDING' }
      },
      'POST /api/friends/requests/req-in-1/accept': () => ({
        friendshipId: 'req-in-1',
        userId: 'u-in',
        displayName: 'Piotr Zielinski',
        sharingPortfolio: false,
      }),
      'POST /api/friends/requests/req-in-1/reject': () => null,
      'DELETE /api/friends/requests/req-out-1': () => null,
      'DELETE /api/friends/f-1': () => null,
    })

    renderWithProviders(<FriendsPage />)
    await screen.findByRole('table')

    await userEvent.click(screen.getByRole('button', { name: '1M' }))
    await waitFor(() =>
      expect(
        calls.some((c) => c.url === '/api/friends/leaderboard' && c.params?.timeframe === '1M'),
      ).toBe(true),
    )

    const portfolioSelect = screen.getByRole('combobox')
    await userEvent.selectOptions(portfolioSelect, '')
    await waitFor(() =>
      expect(
        calls.some(
          (c) =>
            c.method?.toUpperCase() === 'PUT' &&
            c.url === '/api/friends/settings/portfolio' &&
            c.data?.portfolioId === null,
        ),
      ).toBe(true),
    )

    const codeInput = screen.getByRole('textbox')
    await userEvent.type(codeInput, 'BAD00000')
    await userEvent.click(screen.getByRole('button', { name: /add|send|wyślij|dodaj/i }))
    expect(await screen.findByText(/invalid friend code/i)).toBeInTheDocument()

    await userEvent.clear(codeInput)
    await userEvent.type(codeInput, 'XYZ98765')
    await userEvent.click(screen.getByRole('button', { name: /add|send|wyślij|dodaj/i }))
    await waitFor(() =>
      expect(
        calls.some(
          (c) =>
            c.method?.toUpperCase() === 'POST' &&
            c.url === '/api/friends/requests' &&
            c.data?.friendCode === 'XYZ98765',
        ),
      ).toBe(true),
    )

    await userEvent.click(screen.getByRole('button', { name: /regenerate|odśwież|generuj/i }))
    await userEvent.click(screen.getAllByRole('button', { name: /regenerate|odśwież|generuj/i }).at(-1)!)
    await waitFor(() =>
      expect(
        calls.some(
          (c) => c.method?.toUpperCase() === 'POST' && c.url === '/api/friends/code/regenerate',
        ),
      ).toBe(true),
    )

    await userEvent.click(screen.getByRole('button', { name: /accept|akceptuj/i }))
    await waitFor(() =>
      expect(
        calls.some(
          (c) =>
            c.method?.toUpperCase() === 'POST' &&
            c.url === '/api/friends/requests/req-in-1/accept',
        ),
      ).toBe(true),
    )

    await userEvent.click(screen.getByRole('button', { name: /cancel|anuluj/i }))
    await waitFor(() =>
      expect(
        calls.some(
          (c) =>
            c.method?.toUpperCase() === 'DELETE' &&
            c.url === '/api/friends/requests/req-out-1',
        ),
      ).toBe(true),
    )

    const removeButtons = screen.getAllByRole('button', { name: /remove|delete|usuń/i })
    await userEvent.click(removeButtons[0])
    await userEvent.click(screen.getByRole('button', { name: /^delete$|^usuń$/i }))
    await waitFor(() =>
      expect(
        calls.some(
          (c) => c.method?.toUpperCase() === 'DELETE' && c.url === '/api/friends/f-1',
        ),
      ).toBe(true),
    )
  })
})
