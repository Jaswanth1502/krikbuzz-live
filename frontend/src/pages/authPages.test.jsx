import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { vi } from 'vitest'
import LoginPage from './LoginPage.jsx'
import { RequireAdmin } from '../routes/guards.jsx'
import { authApi } from '../services/api.js'
import { useAuthStore } from '../store/authStore.js'

vi.mock('../services/api.js', () => ({ authApi: { login: vi.fn() } }))
vi.mock('../services/liveSocket.js', () => ({ resetConnection: vi.fn() }))

const loginAt = (path = '/login') => render(
  <MemoryRouter initialEntries={[path]}>
    <Routes><Route path="/login" element={<LoginPage />} /><Route path="/" element={<p>home page</p>} /><Route path="/matches/7/chat" element={<p>chat page</p>} /></Routes>
  </MemoryRouter>,
)

describe('auth pages', () => {
  beforeEach(() => useAuthStore.setState({ user: null, accessToken: null, refreshToken: null }))

  it('logs in and stores the session', async () => {
    authApi.login.mockResolvedValue({ accessToken: 'a', refreshToken: 'r', user: { id: 1, username: 'fan', role: 'USER' } })
    loginAt()
    fireEvent.change(screen.getByLabelText('Username or email'), { target: { value: ' fan ' } })
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'secret123' } })
    fireEvent.click(screen.getByRole('button', { name: 'Log in' }))
    expect(await screen.findByText('home page')).toBeInTheDocument()
    expect(authApi.login).toHaveBeenCalledWith('fan', 'secret123')
    expect(useAuthStore.getState().user.username).toBe('fan')
  })

  it('returns to the page the fan came from', async () => {
    authApi.login.mockResolvedValue({ accessToken: 'a', refreshToken: 'r', user: { id: 1, username: 'fan', role: 'USER' } })
    loginAt({ pathname: '/login', state: { from: '/matches/7/chat' } })
    fireEvent.change(screen.getByLabelText('Username or email'), { target: { value: 'fan' } })
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'secret123' } })
    fireEvent.click(screen.getByRole('button', { name: 'Log in' }))
    expect(await screen.findByText('chat page')).toBeInTheDocument()
  })

  it('shows a clear message for wrong credentials', async () => {
    authApi.login.mockRejectedValue({ response: { status: 401, data: {} } })
    loginAt()
    fireEvent.change(screen.getByLabelText('Username or email'), { target: { value: 'fan' } })
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'nope' } })
    fireEvent.click(screen.getByRole('button', { name: 'Log in' }))
    expect(await screen.findByText('Wrong username/email or password')).toBeInTheDocument()
  })

  it('keeps admin pages from regular users and sends guests to log in', async () => {
    const admin = () => render(
      <MemoryRouter initialEntries={['/admin']}>
        <Routes><Route path="/admin" element={<RequireAdmin><p>secret admin</p></RequireAdmin>} /><Route path="/login" element={<p>login form</p>} /></Routes>
      </MemoryRouter>,
    )
    const { unmount } = admin()
    await waitFor(() => expect(screen.getByText('login form')).toBeInTheDocument())
    unmount()
    useAuthStore.setState({ user: { id: 1, role: 'USER' } })
    admin()
    expect(screen.getByText('This page is for administrators.')).toBeInTheDocument()
    expect(screen.queryByText('secret admin')).not.toBeInTheDocument()
  })
})
