import { useNavigate } from 'react-router-dom'
import { useAuthStore } from '../store/authStore.js'
import { authApi } from '../services/api.js'
import { resetConnection } from '../services/liveSocket.js'

/** Revokes the refresh token on the server (best effort), clears the session and returns home. */
export default function useLogout() {
  const { refreshToken, clear } = useAuthStore()
  const navigate = useNavigate()
  return async () => {
    try {
      if (refreshToken) await authApi.logout(refreshToken)
    } catch {
      // the session is cleared locally either way
    }
    clear()
    resetConnection()
    navigate('/')
  }
}
