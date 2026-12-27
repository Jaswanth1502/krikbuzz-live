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
    cricketData: vi.fn(),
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

const renderScorecard = (match = liveMatch, lines = []) => render(
  <MemoryRouter>
    <MatchContext.Provider value={{ match, events: [], state: { innings: [], snapshot: { lines } }, name: (id) => id, teamName: (id) => id }}>
      <ScorecardPage />
    </MatchContext.Provider>
  </MemoryRouter>,
)

describe('ScorecardPage admin Load scorecard button', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    adminApi.cricketData.mockResolvedValue({ scorecards: { refreshesLeft: 4, cost: 10, keptForLiveScores: 0, resetsAt: '2026-12-27T00:00:00Z' } })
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
    expect(await screen.findByText('Virat Kohli')).toBeInTheDocument()
    expect(screen.getByText(/Updated/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Refresh scorecard/i })).toBeInTheDocument()
    expect(await screen.findByText(/4 refreshes left until/)).toBeInTheDocument()
    expect(adminApi.cricketData).toHaveBeenCalledTimes(2)
  })

  it('explains when no refreshes are left', async () => {
    useAuthStore.setState({ user: { id: 1, role: 'ADMIN', username: 'admin' } })
    adminApi.cricketData.mockResolvedValue({ scorecards: { refreshesLeft: 0, cost: 10, keptForLiveScores: 10, resetsAt: '2026-12-27T00:00:00Z' } })
    renderScorecard()
    expect(await screen.findByText(/No refreshes left until .*kept for live scores/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Load scorecard/i })).toBeDisabled()
  })
})

describe('ScorecardPage for a finished match of any team', () => {
  const finished = {
    id: 7, source: 'CRICKETDATA', externalId: 'ext-7', status: 'COMPLETED', format: 'T20', resultText: 'Perth Scorchers won by 12 runs',
    homeTeam: { id: 1, name: 'Sydney Sixers' }, awayTeam: { id: 2, name: 'Perth Scorchers' }, winnerTeamId: 2,
  }
  const sixers = { inning: 'Sydney Sixers Inning 1', runs: 150, wickets: 8, overs: '20', extras: 7 }
  const scorchers = { inning: 'Perth Scorchers Inning 1', runs: 162, wickets: 6, overs: '20', extras: 9 }
  const titles = () => screen.getAllByRole('tab').map((h) => h.textContent)

  beforeEach(() => useAuthStore.setState({ user: null }))

  it('has a tab per innings in batting order, with extras, total and target', async () => {
    matchApi.scorecard.mockResolvedValue({
      available: true, finalCard: true, updatedAt: '2026-12-26T12:00:00Z',
      innings: [
        { ...sixers, batting: [{ name: 'Batter One', dismissal: 'b Bowler Two', runs: 40, balls: 30, fours: 4, sixes: 1, notOut: false }],
          bowling: [{ name: 'Bowler Two', overs: '4', maidens: 0, runs: 25, wickets: 3, economy: 6.25, wides: 3, noBalls: 1 }] },
        { ...scorchers, batting: [{ name: 'Batter Three', dismissal: 'not out', runs: 70, balls: 45, fours: 6, sixes: 3, notOut: true }], bowling: [] },
      ],
    })
    renderScorecard(finished)
    expect(await screen.findByText('Batter Three')).toBeInTheDocument()
    expect(screen.queryByText('Batter One')).not.toBeInTheDocument()
    expect(titles()).toEqual(['Perth Scorchers162/6(20 ov)', 'Sydney Sixers150/8(20 ov)'])
    fireEvent.click(screen.getByRole('tab', { name: /Sydney Sixers/ }))
    expect(screen.getByText('Batter One').closest('td')).toHaveTextContent('Batter Oneb Bowler Two')
    expect(screen.getByText('wd 3, nb 1')).toBeInTheDocument()
    expect(screen.getByText('20 ov · RR 7.50 · Target 163')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /scorecard/i })).not.toBeInTheDocument()
  })

  it('shows the totals with team names while figures are not loaded', async () => {
    matchApi.scorecard.mockResolvedValue({ available: false, note: 'Not loaded yet.', innings: [] })
    renderScorecard(finished, [sixers, scorchers])
    expect(await screen.findByText('Not loaded yet.')).toBeInTheDocument()
    expect(titles()).toEqual(['Perth Scorchers162/6(20 ov)', 'Sydney Sixers150/8(20 ov)'])
    expect(screen.queryByText(/Inning 1/)).not.toBeInTheDocument()
  })
})
