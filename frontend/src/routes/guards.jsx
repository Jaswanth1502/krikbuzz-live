import { Navigate, useLocation } from 'react-router-dom'
import { isAdmin, useAuthStore } from '../store/authStore.js'

export function RequireAuth({ children }) {
  const user = useAuthStore((s) => s.user)
  const location = useLocation()
  if (!user) return <Navigate to="/login" replace state={{ from: location.pathname }} />
  return children
}

export function RequireAdmin({ children }) {
  const user = useAuthStore((s) => s.user)
  const location = useLocation()
  if (!user) return <Navigate to="/login" replace state={{ from: location.pathname }} />
  if (!isAdmin(user)) return <p className="text-gray-300">This page is for administrators.</p>
  return children
}
