import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { vi } from 'vitest'
import { MatchContext } from '../context/MatchContext.jsx'
import CommentaryPage from './CommentaryPage.jsx'
import MatchAnalyticsPage from './MatchAnalyticsPage.jsx'
import PredictionsPage from './PredictionsPage.jsx'
import { aiApi, matchApi, predictionApi } from '../services/api.js'
import { useAuthStore } from '../store/authStore.js'
import { liveValue, match as demo } from '../test/fixtures.js'

vi.mock('../services/api.js', () => ({
  aiApi: { commentary: vi.fn(), insights: vi.fn() },
  matchApi: { scorecard: vi.fn(), winProbability: vi.fn() },
  predictionApi: { summary: vi.fn(), mine: vi.fn(), submit: vi.fn() },
}))
vi.mock('../services/liveSocket.js', () => ({ subscribe: vi.fn(() => () => {}) }))

const snap = (sequence, runs, wickets, overs) => ({
  sequence, type: 'SCORE_SNAPSHOT',
  payload: JSON.stringify({ statusText: 'Live', lines: [{ inning: 'Demo Emeralds Inning 1', runs, wickets, overs }] }),
})
const events = [snap(1, 14, 0, '2'), snap(2, 41, 2, '6.2')]
const real = (overrides = {}, evts = events) => liveValue({
  match: { ...demo, source: 'CRICKETDATA', ...overrides },
  state: { innings: [], snapshot: JSON.parse(evts[evts.length - 1].payload) },
  events: evts, players: {},
})
const show = (ui, value) => render(<MemoryRouter><MatchContext.Provider value={value}>{ui}</MatchContext.Provider></MemoryRouter>)

beforeEach(() => {
  vi.clearAllMocks()
  useAuthStore.setState({ user: { id: 5, username: 'fan' } })
  aiApi.commentary.mockResolvedValue([])
  matchApi.scorecard.mockResolvedValue({ available: false, note: 'Not synced' })
  matchApi.winProbability.mockResolvedValue({
    available: true, note: 'Model note', modelVersion: 'v1', evaluated: true,
    series: [{ sequence: 1, homeWinProbability: 0.6 }, { sequence: 2, homeWinProbability: 0.45 }],
    latest: { sequence: 2, homeWinProbability: 0.45 },
    turningPoints: [{ sequence: 2, before: 0.6, after: 0.45, swing: -0.15 }],
  })
})

describe('real matches', () => {
  it('analytics shows the worm, Manhattan, win probability and turning points from score updates', async () => {
    show(<MatchAnalyticsPage />, real())
    expect(await screen.findByText('Worm: cumulative runs')).toBeInTheDocument()
    expect(screen.getByText('Manhattan: runs per over')).toBeInTheDocument()
    expect(await screen.findByText(/Innings 1, 6.2 \(2 wickets\): DEM 60% → 45%/)).toBeInTheDocument()
  })

  it('analytics shows totals, not a worm, when only the final score is known', async () => {
    show(<MatchAnalyticsPage />, real({ status: 'COMPLETED' }, [snap(1, 160, 6, '20')]))
    expect(await screen.findByText('Innings totals')).toBeInTheDocument()
    expect(screen.queryByText('Worm: cumulative runs')).not.toBeInTheDocument()
  })

  it('commentary describes each update', () => {
    show(<CommentaryPage />, real())
    expect(screen.getAllByRole('listitem')[0]).toHaveTextContent('Demo Emeralds 41/2 after 6.2 overs')
    expect(screen.getByText('27 runs and 2 wickets in the last 4.2 overs.')).toBeInTheDocument()
  })

  it('predictions offer the first-innings score but not player picks', async () => {
    predictionApi.summary.mockResolvedValue({ matchId: 7, open: true, matchWinner: [] })
    predictionApi.mine.mockResolvedValue([])
    show(<PredictionsPage />, real({ status: 'SCHEDULED' }))
    expect(await screen.findByLabelText('First-innings score')).toBeInTheDocument()
    expect(screen.queryByLabelText('Top scorer')).not.toBeInTheDocument()
    expect(screen.getAllByText('Demo matches only')).toHaveLength(2)
  })
})
