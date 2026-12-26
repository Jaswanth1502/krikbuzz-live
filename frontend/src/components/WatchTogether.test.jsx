import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { vi } from 'vitest'
import WatchTogether from './WatchTogether.jsx'
import { chatApi, matchApi } from '../services/api.js'
import { match } from '../test/fixtures.js'

vi.mock('../services/api.js', () => ({ matchApi: { video: vi.fn() }, chatApi: { history: vi.fn(), send: vi.fn() }, adminApi: {} }))
vi.mock('../services/liveSocket.js', () => ({ subscribe: () => () => {} }))

it('shows the video, the labelled score and Fan chat together', async () => {
  matchApi.video.mockResolvedValue({ available: true, stream: { kind: 'YOUTUBE', embedUrl: 'https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ', attribution: 'Club XI' } })
  chatApi.history.mockResolvedValue([{ id: 1, userId: 5, username: 'riya', content: 'What a six!', createdAt: '2026-12-26T10:00:00Z' }])
  render(<MemoryRouter><WatchTogether match={match} state={null} /></MemoryRouter>)
  expect(await screen.findByText('What a six!')).toBeInTheDocument()
  expect(await screen.findByTitle(/live video$/)).toBeInTheDocument()
  expect(screen.getByText('Simulated')).toBeInTheDocument() // a demo match is always labelled
})
