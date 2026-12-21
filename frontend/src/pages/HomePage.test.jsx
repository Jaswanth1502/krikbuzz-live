import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { vi } from 'vitest'
import HomePage from './HomePage.jsx'
import { fetchBackendInfo } from '../services/systemService.js'
import { matchApi } from '../services/api.js'
import { match } from '../test/fixtures.js'

vi.mock('../services/systemService.js', () => ({ fetchBackendInfo: vi.fn() }))
vi.mock('../services/api.js', () => ({ matchApi: { list: vi.fn() } }))

const renderPage = () => render(<MemoryRouter><HomePage /></MemoryRouter>)

describe('HomePage', () => {
  beforeEach(() => {
    matchApi.list.mockImplementation((p) => Promise.resolve({ content: p.status === 'COMPLETED' ? [] : [match], page: { totalPages: 1 } }))
  })

  it('shows live matches with their data source and the backend version', async () => {
    fetchBackendInfo.mockResolvedValue({ service: 'krikbuzz-backend', version: '0.1.0' })
    renderPage()
    expect(screen.getByText('Checking…')).toBeInTheDocument()
    expect(await screen.findByText(/Online · v0.1.0/)).toBeInTheDocument()
    expect(await screen.findByText('Demo Emeralds')).toBeInTheDocument()
    expect(screen.getByText('Simulated')).toBeInTheDocument()
    expect(screen.getByText('No completed matches yet.')).toBeInTheDocument()
    expect(matchApi.list).toHaveBeenCalledWith(expect.objectContaining({ status: ['LIVE', 'PAUSED', 'INNINGS_BREAK'] }))
  })

  it('shows an error state when the backend is unreachable', async () => {
    fetchBackendInfo.mockRejectedValue(new Error('Network Error'))
    matchApi.list.mockRejectedValue(new Error('Network Error'))
    renderPage()
    expect(await screen.findByText(/Unreachable \(Network Error\)/)).toBeInTheDocument()
    expect((await screen.findAllByRole('alert')).length).toBeGreaterThan(0)
  })
})
