import { AlertTriangle, Inbox, Loader2 } from 'lucide-react'

export function Card({ title, action, children, className = '' }) {
  return (
    <section className={`kb-card bg-panel ring-1 ring-line ${className}`}>
      {(title || action) && (
        <header className="flex items-center justify-between gap-3 border-b border-line-strong px-4 py-3">
          {title && <h2 className="kb-display text-sm tracking-wider text-muted">{title}</h2>}
          {action}
        </header>
      )}
      <div className="p-4">{children}</div>
    </section>
  )
}

export function Loading({ label = 'Loading…' }) {
  return (
    <div role="status" className="flex items-center gap-2 py-6 text-muted">
      <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" /> {label}
    </div>
  )
}

export function ErrorState({ message, onRetry }) {
  return (
    <div role="alert" className="flex flex-wrap items-center gap-3 rounded-lg bg-danger/10 px-4 py-3 text-danger ring-1 ring-danger/30">
      <AlertTriangle className="h-4 w-4" aria-hidden="true" />
      <span>{message}</span>
      {onRetry && (
        <button type="button" onClick={onRetry} className="ml-auto text-sm underline">
          Try again
        </button>
      )}
    </div>
  )
}

export function EmptyState({ children }) {
  return (
    <div className="flex items-center gap-2 py-6 text-muted">
      <Inbox className="h-4 w-4" aria-hidden="true" /> {children}
    </div>
  )
}

/** Renders loading / error / empty states, or children when data is ready. */
export function AsyncBlock({ loading, error, onRetry, empty, emptyText = 'Nothing here yet.', children }) {
  if (loading) return <Loading />
  if (error) return <ErrorState message={error} onRetry={onRetry} />
  if (empty) return <EmptyState>{emptyText}</EmptyState>
  return children
}

export function Button({ variant = 'primary', className = '', ...props }) {
  const styles = {
    primary: 'bg-accent text-on-accent hover:bg-accent-hover disabled:opacity-40',
    ghost: 'bg-raised text-soft ring-1 ring-line-strong hover:bg-raised-2 disabled:opacity-50',
    danger: 'bg-live text-on-live hover:opacity-90 disabled:opacity-50',
  }
  return (
    <button
      type="button"
      className={`kb-card inline-flex items-center justify-center gap-2 px-4 py-2 text-sm font-semibold transition disabled:cursor-not-allowed ${styles[variant]} ${className}`}
      {...props}
    />
  )
}

export function Field({ label, children, hint }) {
  return (
    <label className="block space-y-1 text-sm">
      <span className="text-soft">{label}</span>
      {children}
      {hint && <span className="block text-xs text-faint">{hint}</span>}
    </label>
  )
}

export const inputClass =
  'w-full rounded-lg bg-canvas px-3 py-2 text-ink ring-1 ring-line-strong placeholder:text-faint focus:outline-none focus:ring-accent'

export function Pill({ children, tone = 'neutral' }) {
  const tones = {
    neutral: 'bg-raised-2 text-soft',
    live: 'bg-live text-on-live',
    sim: 'bg-warn/15 text-warn ring-1 ring-warn/40',
    real: 'bg-info/15 text-info ring-1 ring-info/40',
    accent: 'bg-accent/15 text-accent-text ring-1 ring-accent/40',
    good: 'bg-good/15 text-good ring-1 ring-good/40',
    bad: 'bg-danger/15 text-danger ring-1 ring-danger/40',
  }
  return <span className={`inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-xs font-semibold ${tones[tone]}`}>{children}</span>
}
