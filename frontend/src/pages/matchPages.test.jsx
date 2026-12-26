import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { vi } from 'vitest'
import { MatchContext } from '../context/MatchContext.jsx'
import ScorecardPage from './ScorecardPage.jsx'
import CommentaryPage from './CommentaryPage.jsx'
import PredictionsPage from './PredictionsPage.jsx'
import FanChatPage from './FanChatPage.jsx'
import { aiApi, chatApi, predictionApi } from '../services/api.js'
import { subscribe } from '../services/liveSocket.js'
import { useAuthStore } from '../store/authStore.js'
import { liveValue } from '../test/fixtures.js'

vi.mock('../services/api.js', () => ({
  aiApi: { commentary: vi.fn(), summary: vi.fn() },
  chatApi: { history: vi.fn(), send: vi.fn() },
  predictionApi: { summary: vi.fn(), mine: vi.fn(), submit: vi.fn() },
  matchApi: { winProbability: vi.fn(() => Promise.resolve({ available: false })) },
}))
vi.mock('../services/liveSocket.js', () => ({ subscribe: vi.fn(() => () => {}) }))

const renderWith = (ui, value = liveValue()) =>
  render(<MemoryRouter><MatchContext.Provider value={value}>{ui}</MatchContext.Provider></MemoryRouter>)

beforeEach(() => {
  vi.clearAllMocks()
  useAuthStore.setState({ user: null, accessToken: null, refreshToken: null })
  aiApi.commentary.mockResolvedValue([])
})

describe('ScorecardPage', () => {
  it('shows batting in batting order with dismissals, extras and fall of wickets', () => {
    renderWith(<ScorecardPage />)
    const rows = screen.getAllByRole('row')
    expect(within(rows[1]).getByText('Asha Rao')).toBeInTheDocument()
    expect(within(rows[1]).getByText('b Cal Moss')).toBeInTheDocument()
    expect(within(rows[2]).getByText('batting')).toBeInTheDocument()
    expect(screen.getByText('b 0, lb 0, wd 1, nb 0')).toBeInTheDocument()
    expect(screen.getByText('5-1').closest('li')).toHaveTextContent('5-1 Asha Rao, 0.3 ov'); expect(screen.getByText('Fall of wickets')).toBeInTheDocument()
    expect(screen.getByText('0.4')).toBeInTheDocument() // bowler overs
  })

  it('shows the total when only a provider snapshot exists', () => {
    renderWith(<ScorecardPage />, liveValue({ events: [], state: { innings: [], snapshot: { lines: [{ inning: 'A Inning 1', runs: 150, wickets: 3, overs: '20' }] } } }))
    expect(screen.getByRole('tab')).toHaveTextContent('A150/3(20 ov)')
    expect(screen.getByText('20 ov · RR 7.50')).toBeInTheDocument()
  })
})

describe('CommentaryPage', () => {
  it('lists deliveries newest first with factual descriptions', async () => {
    renderWith(<CommentaryPage />)
    const items = screen.getAllByRole('listitem')
    expect(items[0]).toHaveTextContent('Cal Moss to Ben Ito: FOUR')
    expect(screen.getByText(/OUT Bowled \(Asha Rao\)/)).toBeInTheDocument()
    expect(screen.getByText('Cal Moss to Asha Rao: wide')).toBeInTheDocument()
    await waitFor(() => expect(subscribe).toHaveBeenCalledWith('/topic/matches/7/ai', expect.any(Function)))
  })
})

describe('PredictionsPage', () => {
  it('asks anonymous users to log in', async () => {
    predictionApi.summary.mockResolvedValue({ matchId: 7, open: true, matchWinner: [] })
    renderWith(<PredictionsPage />)
    expect(screen.getByText(/to make predictions/)).toBeInTheDocument()
  })

  it('submits a winner pick while open and shows the crowd split', async () => {
    useAuthStore.setState({ user: { id: 5, username: 'fan' } })
    predictionApi.summary.mockResolvedValue({ matchId: 7, open: true, matchWinner: [{ value: '1', votes: 3 }, { value: '2', votes: 1 }] })
    predictionApi.mine.mockResolvedValue([])
    predictionApi.submit.mockResolvedValue({})
    const live = liveValue()
    renderWith(<PredictionsPage />, { ...live, match: { ...live.match, status: 'SCHEDULED' } })
    fireEvent.change(await screen.findByLabelText('Match winner'), { target: { value: '2' } })
    fireEvent.click(screen.getAllByRole('button', { name: 'Predict' })[0])
    await waitFor(() => expect(predictionApi.submit).toHaveBeenCalledWith(7, 'MATCH_WINNER', '2'))
    expect(await screen.findByText(/Prediction saved/)).toBeInTheDocument()
    expect(screen.getByText('75% · 3')).toBeInTheDocument()
  })

  it('hides inputs once locked', async () => {
    useAuthStore.setState({ user: { id: 5, username: 'fan' } })
    predictionApi.summary.mockResolvedValue({ matchId: 7, open: false, matchWinner: [] })
    predictionApi.mine.mockResolvedValue([{ id: 1, type: 'MATCH_WINNER', value: '1', status: 'LOCKED', pointsAwarded: 0 }])
    renderWith(<PredictionsPage />)
    expect(await screen.findByText('Predictions are locked for this match.')).toBeInTheDocument()
    expect(screen.getByText(/Your pick: Demo Emeralds/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Predict|Update/ })).not.toBeInTheDocument()
  })
})

describe('FanChatPage', () => {
  it('shows history, appends live messages and removes hidden ones', async () => {
    useAuthStore.setState({ user: { id: 5, username: 'fan' } })
    chatApi.history.mockResolvedValue([{ id: 2, userId: 9, username: 'b', content: 'second', createdAt: '2026-12-21T10:01:00Z' },
      { id: 1, userId: 9, username: 'b', content: 'first', createdAt: '2026-12-21T10:00:00Z' }])
    let handler
    subscribe.mockImplementation((dest, h) => { if (dest.endsWith('/chat')) handler = h; return () => {} })
    renderWith(<FanChatPage />)
    expect(await screen.findByText('first')).toBeInTheDocument()
    handler({ kind: 'MESSAGE', message: { id: 3, userId: 8, username: 'c', content: 'live one', createdAt: '2026-12-21T10:02:00Z' } })
    expect(await screen.findByText('live one')).toBeInTheDocument()
    handler({ kind: 'REMOVED', removedId: 1 })
    await waitFor(() => expect(screen.queryByText('first')).not.toBeInTheDocument())
  })

  it('shows the moderation reason when a message is rejected', async () => {
    useAuthStore.setState({ user: { id: 5, username: 'fan' } })
    chatApi.history.mockResolvedValue([])
    chatApi.send.mockRejectedValue({ response: { data: { detail: 'Links are not allowed in match chat' } } })
    renderWith(<FanChatPage />)
    fireEvent.change(await screen.findByLabelText('Message'), { target: { value: 'see www.x.com' } })
    fireEvent.click(screen.getByRole('button', { name: 'Send' }))
    expect(await screen.findByText('Links are not allowed in match chat')).toBeInTheDocument()
  })
})
