import axios from 'axios'
import { useAuthStore } from '../store/authStore.js'

const baseURL = import.meta.env.VITE_API_BASE_URL || '/api/v1'

/** Shared Axios instance. In dev, Vite proxies /api to the Spring Boot backend. */
// indexes: null -> repeated keys (status=LIVE&status=PAUSED), which Spring binds to a list
const apiClient = axios.create({ baseURL, timeout: 15000, paramsSerializer: { indexes: null } })

apiClient.interceptors.request.use((config) => {
  const token = useAuthStore.getState().accessToken
  if (token && !config.headers.Authorization) config.headers.Authorization = `Bearer ${token}`
  return config
})

// One refresh at a time: concurrent 401s wait for the same refresh call.
let refreshing = null

async function exchangeToken(expiredToken) {
  // Refresh tokens work once. Another tab may have used this one already, so read what it saved first.
  useAuthStore.persist?.rehydrate()
  const { accessToken, refreshToken, setSession, clear } = useAuthStore.getState()
  if (accessToken && accessToken !== expiredToken) return accessToken
  if (!refreshToken) throw new Error('No refresh token')
  try {
    const { data } = await axios.post(`${baseURL}/auth/refresh`, { refreshToken }, { timeout: 15000 })
    setSession(data)
    return data.accessToken
  } catch (e) {
    // Sign out only when the server refuses the token, not when it is restarting or the network is down.
    const status = e.response?.status
    if (status >= 400 && status < 500 && status !== 429) clear()
    throw e
  }
}

/** Exchanges the refresh token for a new access token, one tab and one call at a time. */
export function refreshSession(expiredToken) {
  const run = () => exchangeToken(expiredToken)
  refreshing ??= (navigator.locks ? navigator.locks.request('krikbuzz-refresh', run) : run())
    .finally(() => { refreshing = null })
  return refreshing
}

apiClient.interceptors.response.use(
  (response) => response,
  async (error) => {
    const original = error.config
    const isAuthCall = original?.url?.startsWith('/auth/')
    if (error.response?.status === 401 && original && !original._retried && !isAuthCall
        && useAuthStore.getState().refreshToken) {
      original._retried = true
      const used = String(original.headers.Authorization ?? '').replace('Bearer ', '')
      try {
        original.headers.Authorization = `Bearer ${await refreshSession(used)}`
      } catch {
        if (useAuthStore.getState().refreshToken) throw error
        delete original.headers.Authorization // signed out: public pages still load for a guest
      }
      return apiClient(original)
    }
    return Promise.reject(error)
  },
)

/** Human-readable message from an RFC 7807 problem response or a network error. */
export function errorMessage(error) {
  const d = error?.response?.data
  // upstream AI trouble: the technical detail is for logs, fans get a plain message
  if (d?.aiError === 'TRANSIENT') return 'The AI service is busy or unreachable right now. Please try again in a minute.'
  if (d?.aiError === 'RATE_LIMITED') return 'The AI service has reached its usage limit. Please try again later.'
  if (d?.errors) return Object.entries(d.errors).map(([k, v]) => `${k}: ${v}`).join(', ')
  // no answer from the app itself: offline, or the server is asleep or restarting
  const status = error?.response?.status
  if (error?.code === 'ERR_NETWORK' || error?.code === 'ECONNABORTED' || (status >= 502 && status <= 504 && !d?.detail)) {
    return 'Krikbuzz is not answering right now. It may be waking up, so please try again in a minute.'
  }
  return d?.detail || d?.message || error?.message || 'Something went wrong'
}

export default apiClient
