import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { vi } from 'vitest'
import LiveMatchesPage from './LiveMatchesPage.jsx'
import { matchApi } from '../services/api.js'

vi.mock('../services/api.js', () => ({
  matchApi: {
    list: vi.fn(),
    byCategory: vi.fn(),
  },
}))

const sampleMatch = (id, home, away, category, tournamentName, status = 'LIVE') => ({
  id,
  source: 'CRICKETDATA',
  format: 'T20',
  oversPerInnings: 20,
  status,
  category,
  tournament: tournamentName ? { id: 100 + id, name: tournamentName } : null,
  homeTeam: { id: id * 10 + 1, name: home, shortName: home.slice(0, 3).toUpperCase() },
  awayTeam: { id: id * 10 + 2, name: away, shortName: away.slice(0, 3).toUpperCase() },
  scores: [],
  scheduledStart: '2026-12-26T10:00:00Z',
  venue: 'Test Ground',
})

const byCatData = [
  { category: 'INTERNATIONAL', total: 2, matches: [sampleMatch(1, 'South Africa', 'England', 'INTERNATIONAL', 'England tour of South Africa')] },
  { category: 'LEAGUES', total: 3, matches: [sampleMatch(2, 'Sydney Sixers', 'Brisbane Heat', 'LEAGUES', 'Big Bash League 2026-27')] },
  { category: 'DOMESTIC', total: 0, matches: [] },
  { category: 'WOMEN', total: 1, matches: [sampleMatch(3, 'India Women', 'Australia Women', 'WOMEN', 'India Women tour of Australia')] },
  { category: 'OTHER', total: 1, matches: [sampleMatch(4, 'Demo A', 'Demo B', 'OTHER', null)] },
]

const renderAt = (url = '/matches') => render(
  <MemoryRouter initialEntries={[url]}>
    <Routes>
      <Route path="/matches" element={<LiveMatchesPage />} />
    </Routes>
  </MemoryRouter>,
)

describe('LiveMatchesPage', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    matchApi.byCategory.mockResolvedValue(byCatData)
    matchApi.list.mockResolvedValue({
      content: [
        sampleMatch(10, 'Sydney Sixers', 'Brisbane Heat', 'LEAGUES', 'Big Bash League 2026-27'),
        sampleMatch(11, 'Perth Scorchers', 'Melbourne Stars', 'LEAGUES', 'Big Bash League 2026-27'),
        sampleMatch(12, 'Mystery A', 'Mystery B', 'LEAGUES', null),
      ],
      page: { totalPages: 1, number: 0, size: 18, totalElements: 3 },
    })
  })

  it('shows category tabs with counts summing all five categories and hides empty sections on All', async () => {
    renderAt('/matches')
    expect(await screen.findByText('South Africa')).toBeInTheDocument()
    // All = 2 + 3 + 0 + 1 + 1 = 7
    expect(screen.getByRole('button', { name: /All\s*7/ })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /International\s*2/ })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Leagues\s*3/ })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Domestic\s*0/ })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Women\s*1/ })).toBeInTheDocument()
    // Empty Domestic section is hidden; Other section is shown last
    expect(screen.queryByRole('heading', { name: 'Domestic' })).not.toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Other' })).toBeInTheDocument()
    // Other tab is not shown while on All
    expect(screen.queryByRole('button', { name: /^Other\s*1/ })).not.toBeInTheDocument()
  })

  it('opens a category from the URL and groups matches by series', async () => {
    renderAt('/matches?category=LEAGUES')
    expect(await screen.findByRole('heading', { name: 'Big Bash League 2026-27' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Other matches' })).toBeInTheDocument()
    expect(matchApi.list).toHaveBeenCalledWith(expect.objectContaining({
      category: 'LEAGUES',
      liveFirst: true,
      size: 18,
      page: 0,
    }))
  })

  it('opens Other category via See all and keeps filters when switching category', async () => {
    renderAt('/matches')
    await screen.findByText('South Africa')

    fireEvent.change(screen.getByLabelText('Format'), { target: { value: 'T20' } })
    const seeAllButtons = await screen.findAllByRole('button', { name: /See all/ })
    fireEvent.click(seeAllButtons[seeAllButtons.length - 1])

    await waitFor(() => {
      expect(screen.getByRole('button', { name: /Other\s*1/ })).toBeInTheDocument()
    })
    expect(matchApi.list).toHaveBeenCalledWith(expect.objectContaining({
      category: 'OTHER',
      format: 'T20',
      liveFirst: true,
    }))
    expect(screen.getByLabelText('Format')).toHaveValue('T20')
  })

  it('treats unknown category query parameter as All', async () => {
    renderAt('/matches?category=BOGUS')
    expect(await screen.findByRole('heading', { name: 'International' })).toBeInTheDocument()
    expect(matchApi.byCategory).toHaveBeenCalledWith(expect.objectContaining({ perCategory: 6 }))
  })

  it('refreshes silently every 60 seconds only while the tab is visible', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    try {
      renderAt('/matches')
      await screen.findByText('South Africa')
      expect(matchApi.byCategory).toHaveBeenCalledTimes(1)

      Object.defineProperty(document, 'visibilityState', { configurable: true, value: 'hidden' })
      vi.advanceTimersByTime(60_000)
      expect(matchApi.byCategory).toHaveBeenCalledTimes(1)

      Object.defineProperty(document, 'visibilityState', { configurable: true, value: 'visible' })
      vi.advanceTimersByTime(60_000)
      await waitFor(() => expect(matchApi.byCategory).toHaveBeenCalledTimes(2))
      expect(screen.getByText('South Africa')).toBeInTheDocument()
    } finally {
      vi.useRealTimers()
    }
  })
})
