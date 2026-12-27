import { fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { vi } from 'vitest'
import PlayersPage from './PlayersPage.jsx'
import PlayerStatsPage from './PlayerStatsPage.jsx'
import { playerApi } from '../services/api.js'
import { playerOverview } from '../services/wikipedia.js'

vi.mock('../services/api.js', () => ({ playerApi: { search: vi.fn(), get: vi.fn(), stats: vi.fn(), projection: vi.fn() } }))
vi.mock('../services/wikipedia.js', () => ({ playerOverview: vi.fn() }))

const kohli = { id: 5, fullName: 'Virat Kohli', country: 'India', gender: 'male', careerMatches: 844, cricinfoId: '253802' }
const careers = [{
  format: 'TEST', matches: 123, firstMatch: '2011-06-20', lastMatch: '2025-01-03',
  batting: { innings: 210, runs: 9230, balls: 16608, outs: 197, fours: 1027, sixes: 30, highest: '254*', hundreds: 30, fifties: 31, average: 46.85, strikeRate: 55.58 },
  bowling: { innings: 0, balls: 0, runs: 0, wickets: 0, economy: null, average: null, best: null },
}]
const none = { innings: 0, runs: 0, balls: 0, wickets: 0, fours: 0, sixes: 0, highest: 0 }

function open(path) {
  render(
    <MemoryRouter initialEntries={[path]}>
      <Routes><Route path="/players" element={<PlayersPage />} /><Route path="/players/:playerId" element={<PlayerStatsPage />} /></Routes>
    </MemoryRouter>,
  )
}

function search(name) {
  fireEvent.change(screen.getByLabelText('Search players'), { target: { value: name } })
  fireEvent.click(screen.getByRole('button', { name: 'Search' }))
}

describe('Players', () => {
  it('finds a real cricketer by name', async () => {
    playerApi.search.mockResolvedValue({ content: [kohli], page: { totalPages: 1 } })
    open('/players')
    search('Virat Kohli')
    expect(await screen.findByText('India · 844 matches')).toBeInTheDocument()
    expect(playerApi.search).toHaveBeenLastCalledWith(expect.objectContaining({ q: 'Virat Kohli' }))
  })

  it('offers Google when nobody matches', async () => {
    playerApi.search.mockResolvedValue({ content: [], page: { totalPages: 0 } })
    open('/players')
    search('Nobody Known')
    expect(await screen.findByText(/No players found/)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /Search on Google/ }))
      .toHaveAttribute('href', 'https://www.google.com/search?q=Nobody+Known+cricketer')
  })

  it('shows a real player with an attributed overview and career tables', async () => {
    playerApi.get.mockResolvedValue(kohli)
    playerApi.stats.mockResolvedValue({ careers, dataNote: 'Totals from Cricsheet matches.' })
    playerOverview.mockResolvedValue({ title: 'Virat Kohli', intro: 'An Indian cricketer.', url: 'https://en.wikipedia.org/wiki/Virat_Kohli',
      photo: { src: 'https://upload.wikimedia.org/a.jpg', author: 'A Photographer', licence: 'CC BY 2.0', licenceUrl: 'https://cc.example/by', pageUrl: 'https://commons.example/a' } })
    open('/players/5')
    expect(await screen.findByText('An Indian cricketer.')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Virat Kohli' })).toHaveAttribute('href', 'https://en.wikipedia.org/wiki/Virat_Kohli')
    expect(screen.getByText(/A Photographer/)).toBeInTheDocument()
    expect(await screen.findByText('9230')).toBeInTheDocument()
    expect(screen.getByText('2011–2025')).toBeInTheDocument()
    expect(screen.queryByText('Bowling career')).not.toBeInTheDocument()
    expect(playerApi.projection).not.toHaveBeenCalled()
  })

  it('keeps the statistics when Wikipedia cannot be reached', async () => {
    playerApi.get.mockResolvedValue(kohli)
    playerApi.stats.mockResolvedValue({ careers, dataNote: '' })
    playerOverview.mockRejectedValue(new Error('offline'))
    open('/players/5')
    expect(await screen.findByText(/Wikipedia could not be reached/)).toBeInTheDocument()
    expect(await screen.findByText('9230')).toBeInTheDocument()
  })

  it('still shows demo players with their match numbers and projection', async () => {
    playerApi.get.mockResolvedValue({ id: 9, fullName: 'Asha Rao', teamShortName: 'DEM', role: 'BATTER', careerMatches: 0 })
    playerApi.stats.mockResolvedValue({ careers: [], batting: { ...none, innings: 1, runs: 42 }, bowling: none, recentBatting: [], recentBowling: [], dataNote: '' })
    playerApi.projection.mockResolvedValue({ available: false, note: 'ML service is not configured' })
    open('/players/9')
    expect(await screen.findByText('DEM · batter')).toBeInTheDocument()
    expect(await screen.findByText('42')).toBeInTheDocument()
    expect(await screen.findByText('ML service is not configured')).toBeInTheDocument()
  })
})
