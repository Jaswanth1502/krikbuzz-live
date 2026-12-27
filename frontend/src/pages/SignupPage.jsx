import { useState } from 'react'
import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom'
import { authApi } from '../services/api.js'
import { errorMessage } from '../services/apiClient.js'
import { resetConnection } from '../services/liveSocket.js'
import { useAuthStore } from '../store/authStore.js'
import { Button, ErrorState, Field, inputClass } from '../components/ui.jsx'

export default function SignupPage() {
  const [form, setForm] = useState({ email: '', username: '', displayName: '', password: '' })
  const [error, setError] = useState(null)
  const [busy, setBusy] = useState(false)
  const setSession = useAuthStore((s) => s.setSession)
  const user = useAuthStore((s) => s.user)
  const navigate = useNavigate()
  const state = useLocation().state
  const from = state?.from && state.from !== '/' ? state.from : '/matches'
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value })

  const submit = async (e) => {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      const body = { ...form, displayName: form.displayName.trim() || undefined }
      setSession(await authApi.register(body))
      resetConnection()
      navigate(from, { replace: true })
    } catch (err) {
      setError(err.response?.status === 409 ? 'That email or username is already registered' : errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  if (user) return <Navigate to={from} replace />

  return (
    <div className="mx-auto max-w-sm space-y-6">
      <h1 className="kb-display text-2xl font-bold">Create your account</h1>
      <form onSubmit={submit} className="space-y-4">
        <Field label="Email"><input type="email" className={inputClass} value={form.email} onChange={set('email')} autoComplete="email" required /></Field>
        <Field label="Username" hint="3–30 letters, digits or underscores">
          <input className={inputClass} value={form.username} onChange={set('username')} autoComplete="username" required minLength={3} maxLength={30} pattern="[A-Za-z0-9_]+" title="Letters, digits and underscores only" />
        </Field>
        <Field label="Display name (optional)"><input className={inputClass} value={form.displayName} onChange={set('displayName')} maxLength={100} /></Field>
        <Field label="Password" hint="At least 8 characters">
          <input type="password" className={inputClass} value={form.password} onChange={set('password')} autoComplete="new-password" required minLength={8} maxLength={72} />
        </Field>
        {error && <ErrorState message={error} />}
        <Button type="submit" disabled={busy} className="w-full">{busy ? 'Creating…' : 'Sign up'}</Button>
      </form>
      <p className="text-sm text-muted">Already have an account? <Link to="/login" state={state} className="text-accent-text underline">Log in</Link></p>
    </div>
  )
}
