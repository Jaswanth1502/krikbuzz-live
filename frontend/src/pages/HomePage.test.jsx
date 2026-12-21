import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { vi } from 'vitest'
import HomePage from './HomePage.jsx'
import { fetchBackendInfo } from '../services/systemService.js'

vi.mock('../services/systemService.js', () => ({ fetchBackendInfo: vi.fn() }))

const renderPage = () => render(<MemoryRouter><HomePage /></MemoryRouter>)

describe('HomePage', () => {
  it('shows backend version when the backend responds', async () => {
    fetchBackendInfo.mockResolvedValue({ service: 'krikbuzz-backend', version: '0.1.0' })
    renderPage()
    expect(screen.getByText('Checking…')).toBeInTheDocument()
    expect(await screen.findByText(/Online · v0.1.0/)).toBeInTheDocument()
  })

  it('shows an error state when the backend is unreachable', async () => {
    fetchBackendInfo.mockRejectedValue(new Error('Network Error'))
    renderPage()
    expect(await screen.findByText(/Unreachable \(Network Error\)/)).toBeInTheDocument()
  })
})
