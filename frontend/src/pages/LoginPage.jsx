import { useState } from 'react'
import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom'
import { authApi } from '../services/api.js'
import { errorMessage } from '../services/apiClient.js'
import { resetConnection } from '../services/liveSocket.js'
import { useAuthStore } from '../store/authStore.js'
import { Button, ErrorState, Field, inputClass } from '../components/ui.jsx'

export default function LoginPage() {
  const [login, setLogin] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState(null)
  const [busy, setBusy] = useState(false)
  const setSession = useAuthStore((s) => s.setSession)
  const user = useAuthStore((s) => s.user)
  const navigate = useNavigate()
  const from = useLocation().state?.from || '/'

  const submit = async (e) => {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      setSession(await authApi.login(login.trim(), password))
      resetConnection()
      navigate(from, { replace: true })
    } catch (err) {
      setError(err.response?.status === 401 ? 'Wrong username/email or password' : errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  if (user) return <Navigate to={from} replace />

  return (
    <div className="mx-auto max-w-sm space-y-6">
      <h1 className="kb-display text-2xl font-bold">Log in</h1>
      <form onSubmit={submit} className="space-y-4">
        <Field label="Username or email">
          <input className={inputClass} value={login} onChange={(e) => setLogin(e.target.value)} autoComplete="username" required />
        </Field>
        <Field label="Password">
          <input type="password" className={inputClass} value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="current-password" required />
        </Field>
        {error && <ErrorState message={error} />}
        <Button type="submit" disabled={busy} className="w-full">{busy ? 'Logging in…' : 'Log in'}</Button>
      </form>
      <p className="text-sm text-muted">New here? <Link to="/signup" state={{ from }} className="text-accent-text underline">Create an account</Link></p>
    </div>
  )
}
