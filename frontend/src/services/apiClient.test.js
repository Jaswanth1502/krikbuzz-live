import axios from 'axios'
import { vi } from 'vitest'
import apiClient, { errorMessage } from './apiClient.js'
import { useAuthStore } from '../store/authStore.js'

describe('apiClient', () => {
  afterEach(() => vi.restoreAllMocks())

  it('refreshes an expired access token once and retries the request', async () => {
    useAuthStore.setState({ accessToken: 'old', refreshToken: 'r1', user: { id: 1 } })
    const seen = []
    apiClient.defaults.adapter = async (config) => {
      seen.push(config.headers.Authorization)
      if (config.headers.Authorization === 'Bearer old') {
        const err = new Error('401')
        err.config = config
        err.response = { status: 401, data: {} }
        throw err
      }
      return { data: { ok: true }, status: 200, statusText: 'OK', headers: {}, config }
    }
    const post = vi.spyOn(axios, 'post').mockResolvedValue({ data: { accessToken: 'new', refreshToken: 'r2', user: { id: 1 } } })
    const [a, b] = await Promise.all([apiClient.get('/users/me'), apiClient.get('/users/me/predictions')])
    expect(a.data.ok && b.data.ok).toBe(true)
    expect(post).toHaveBeenCalledTimes(1) // concurrent 401s share one refresh
    expect(useAuthStore.getState().refreshToken).toBe('r2')
    expect(seen.filter((h) => h === 'Bearer new')).toHaveLength(2)
  })

  it('signs the user out when the refresh token is rejected', async () => {
    useAuthStore.setState({ accessToken: 'old', refreshToken: 'bad', user: { id: 1 } })
    apiClient.defaults.adapter = async (config) => {
      const err = new Error('401')
      err.config = config
      err.response = { status: 401, data: {} }
      throw err
    }
    vi.spyOn(axios, 'post').mockRejectedValue(new Error('401'))
    await expect(apiClient.get('/users/me')).rejects.toBeTruthy()
    expect(useAuthStore.getState().user).toBeNull()
  })

  it('reads RFC 7807 problem details', () => {
    expect(errorMessage({ response: { data: { detail: 'Match 9 not found' } } })).toBe('Match 9 not found')
    expect(errorMessage({ response: { data: { detail: 'Gemini HTTP 503', aiError: 'TRANSIENT' } } })).toMatch(/AI service is busy/)
    expect(errorMessage({ response: { data: { detail: 'Validation failed', errors: { login: 'must not be blank' } } } })).toBe('login: must not be blank')
  })
})
