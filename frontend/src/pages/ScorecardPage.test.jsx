import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { vi } from 'vitest'
import ScorecardPage from './ScorecardPage.jsx'
import { MatchContext } from '../context/MatchContext.jsx'
import { adminApi, matchApi } from '../services/api.js'
import { useAuthStore } from '../store/authStore.js'

vi.mock('../services/api.js', () => ({
  matchApi: {
    scorecard: vi.fn(),
  },
  adminApi: {
    syncCricketDataScorecard: vi.fn(),
  },
}))

const liveMatch = {
  id: 42,
  source: 'CRICKETDATA',
  externalId: 'ext-42',
  status: 'LIVE',
  homeTeam: { id: 1, name: 'India' },
  awayTeam: { id: 2, name: 'Sri Lanka' },
}

const renderScorecard = () => render(
  <MemoryRouter>
    <MatchContext.Provider value={{ match: liveMatch, state: { innings: [], snapshot: { lines: [] } }, name: (id) => id, teamName: (id) => id }}>
      <ScorecardPage />
    </MatchContext.Provider>
  </MemoryRouter>,
)

describe('ScorecardPage admin Load scorecard button', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    matchApi.scorecard.mockResolvedValue({
      available: false,
      note: 'Full scorecard has not been synced yet.',
      innings: [],
    })
    adminApi.syncCricketDataScorecard.mockResolvedValue({
      available: true,
      updatedAt: '2026-12-26T12:00:00Z',
      innings: [
        {
          inning: 'India Inning 1',
          runs: 180,
          wickets: 4,
          overs: '20',
          extras: 6,
          batting: [{ name: 'Virat Kohli', dismissal: 'not out', runs: 82, balls: 51, fours: 8, sixes: 3, strikeRate: 160.8, notOut: true }],
          bowling: [],
        },
      ],
    })
  })

  it('hides Load scorecard button from regular users', async () => {
    useAuthStore.setState({ user: { id: 2, role: 'USER', username: 'fan' } })
    renderScorecard()
    expect(await screen.findByText(/has not been synced yet/i)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Load scorecard/i })).not.toBeInTheDocument()
  })

  it('lets admins load the scorecard and displays Updated timestamp', async () => {
    useAuthStore.setState({ user: { id: 1, role: 'ADMIN', username: 'admin' } })
    renderScorecard()
    const btn = await screen.findByRole('button', { name: /Load scorecard/i })
    fireEvent.click(btn)

    await waitFor(() => {
      expect(adminApi.syncCricketDataScorecard).toHaveBeenCalledWith('ext-42')
    })
    expect(await screen.findByText('Virat Kohli *')).toBeInTheDocument()
    expect(screen.getByText(/Updated/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Refresh scorecard/i })).toBeInTheDocument()
  })
})
