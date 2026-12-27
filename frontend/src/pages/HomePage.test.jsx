import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { vi } from 'vitest'
import HomePage from './HomePage.jsx'
import { matchApi } from '../services/api.js'
import { match } from '../test/fixtures.js'

vi.mock('../services/api.js', () => ({ matchApi: { list: vi.fn(), streams: vi.fn() } }))

const renderPage = () => render(<MemoryRouter><HomePage /></MemoryRouter>)

describe('HomePage', () => {
  beforeEach(() => {
    matchApi.streams.mockResolvedValue([])
    matchApi.list.mockImplementation((p) =>
      Promise.resolve({ content: p.status.includes('LIVE') ? [match] : [], page: { totalPages: 1 } }),
    )
  })

  it('shows live matches with their data source', async () => {
    renderPage()
    expect(await screen.findByText('Demo Emeralds')).toBeInTheDocument()
    expect(screen.getByText('Simulated')).toBeInTheDocument()
    expect(screen.getByText('No upcoming matches scheduled yet.')).toBeInTheDocument()
    expect(screen.getByText('No completed matches yet.')).toBeInTheDocument()
    expect(matchApi.list).toHaveBeenCalledWith(expect.objectContaining({ status: ['LIVE', 'PAUSED', 'INNINGS_BREAK'] }))
  })

  it('leaves out old fixtures whose result never arrived', async () => {
    const fixture = (id, name, hours) => ({ ...match, id, source: 'CRICKETDATA', status: 'SCHEDULED', homeTeam: { ...match.homeTeam, name },
      scheduledStart: new Date(Date.now() + hours * 3_600_000).toISOString() })
    matchApi.list.mockImplementation((p) => Promise.resolve({ content: p.status.includes('SCHEDULED') ? [fixture(1, 'Next Team', 5), fixture(2, 'Forgotten Team', -48)] : [] }))
    renderPage()
    expect(await screen.findByText('Next Team')).toBeInTheDocument()
    expect(screen.getByText('Upcoming')).toBeInTheDocument()
    expect(screen.queryByText('Forgotten Team')).not.toBeInTheDocument()
  })

  it('shows free official streams that open the watch and chat page', async () => {
    matchApi.streams.mockResolvedValue([{ match: { ...match, id: 77 }, attribution: 'Club channel', thumbnailUrl: null }])
    renderPage()
    expect(await screen.findByText('Free live streams')).toBeInTheDocument()
    expect(screen.getByText('Club channel').closest('a')).toHaveAttribute('href', '/matches/77/live')
  })

  it('shows an error state when the backend is unreachable', async () => {
    matchApi.list.mockRejectedValue(new Error('Network Error'))
    renderPage()
    expect((await screen.findAllByRole('alert')).length).toBeGreaterThan(0)
  })
})
