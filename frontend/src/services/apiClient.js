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

async function refreshSession() {
  const { refreshToken, setSession, clear } = useAuthStore.getState()
  if (!refreshToken) throw new Error('No refresh token')
  try {
    const { data } = await axios.post(`${baseURL}/auth/refresh`, { refreshToken })
    setSession(data)
    return data.accessToken
  } catch (e) {
    clear()
    throw e
  }
}

apiClient.interceptors.response.use(
  (response) => response,
  async (error) => {
    const original = error.config
    const isAuthCall = original?.url?.startsWith('/auth/')
    if (error.response?.status === 401 && original && !original._retried && !isAuthCall
        && useAuthStore.getState().refreshToken) {
      original._retried = true
      refreshing ??= refreshSession().finally(() => { refreshing = null })
      const token = await refreshing
      original.headers.Authorization = `Bearer ${token}`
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
  return d?.detail || d?.message || error?.message || 'Something went wrong'
}

export default apiClient
