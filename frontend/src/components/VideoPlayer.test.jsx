import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { vi } from 'vitest'
import VideoPlayer from './VideoPlayer.jsx'
import { adminApi, matchApi } from '../services/api.js'
import { useAuthStore } from '../store/authStore.js'

vi.mock('../services/api.js', () => ({
  matchApi: { video: vi.fn() },
  adminApi: { attachVideo: vi.fn(), removeVideo: vi.fn() },
}))

const match = { id: 7, status: 'LIVE', homeTeam: { name: 'Emeralds' }, awayTeam: { name: 'Chargers' } }
const none = { available: false, provider: 'licensed-link', message: 'No live video for this match.', stream: null }
const yt = { available: true, provider: 'licensed-link', stream: { kind: 'YOUTUBE', embedUrl: 'https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ', attribution: 'Club XI channel' } }

beforeEach(() => {
  vi.clearAllMocks()
  useAuthStore.setState({ user: null, accessToken: null, refreshToken: null })
})

describe('VideoPlayer', () => {
  it('says so when no licensed stream is attached, and fans get no edit button', async () => {
    matchApi.video.mockResolvedValue(none)
    render(<VideoPlayer match={match} />)
    expect(await screen.findByText('No live video for this match.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Add live video' })).not.toBeInTheDocument()
  })

  it('embeds an attached YouTube stream with its attribution below, never on top', async () => {
    matchApi.video.mockResolvedValue(yt)
    render(<VideoPlayer match={match} />)
    const frame = await screen.findByTitle('Emeralds vs Chargers live video')
    expect(frame.tagName).toBe('IFRAME')
    expect(frame).toHaveAttribute('src', yt.stream.embedUrl)
    expect(screen.getByText('Club XI channel')).toBeInTheDocument()
    // YouTube forbids anything on top of its player, so the frame is alone in its box
    expect(frame.parentElement.children).toHaveLength(1)
  })

  it('lets an admin attach a stream only after confirming the rights', async () => {
    useAuthStore.setState({ user: { id: 1, role: 'ADMIN', username: 'admin' } })
    matchApi.video.mockResolvedValueOnce(none).mockResolvedValueOnce(yt)
    adminApi.attachVideo.mockResolvedValue({})
    render(<VideoPlayer match={match} />)
    fireEvent.click(await screen.findByRole('button', { name: 'Add live video' }))
    fireEvent.change(screen.getByLabelText(/Stream link/), { target: { value: ' https://youtu.be/dQw4w9WgXcQ ' } })
    fireEvent.change(screen.getByLabelText(/Shown as/), { target: { value: 'Club XI channel' } })
    const save = screen.getByRole('button', { name: 'Save stream' })
    expect(save).toBeDisabled()
    fireEvent.click(screen.getByRole('checkbox'))
    fireEvent.click(save)
    await waitFor(() => expect(adminApi.attachVideo).toHaveBeenCalledWith(7, {
      url: 'https://youtu.be/dQw4w9WgXcQ', attribution: 'Club XI channel', rightsConfirmed: true }))
    expect(await screen.findByTitle('Emeralds vs Chargers live video')).toBeInTheDocument()
  })
})
