import { AlertTriangle, Inbox, Loader2 } from 'lucide-react'

export function Card({ title, action, children, className = '' }) {
  return (
    <section className={`rounded-xl bg-charcoal-900 ring-1 ring-charcoal-700 ${className}`}>
      {(title || action) && (
        <header className="flex items-center justify-between gap-3 border-b border-charcoal-700 px-4 py-3">
          {title && <h2 className="text-sm font-semibold uppercase tracking-wide text-gray-300">{title}</h2>}
          {action}
        </header>
      )}
      <div className="p-4">{children}</div>
    </section>
  )
}

export function Loading({ label = 'Loading…' }) {
  return (
    <div role="status" className="flex items-center gap-2 py-6 text-gray-400">
      <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" /> {label}
    </div>
  )
}

export function ErrorState({ message, onRetry }) {
  return (
    <div role="alert" className="flex flex-wrap items-center gap-3 rounded-lg bg-red-500/10 px-4 py-3 text-red-200 ring-1 ring-red-500/30">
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
    <div className="flex items-center gap-2 py-6 text-gray-400">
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
    primary: 'bg-emerald-500 text-pitch-950 hover:bg-emerald-400 disabled:bg-emerald-500/40',
    ghost: 'bg-charcoal-800 text-gray-100 ring-1 ring-charcoal-700 hover:bg-charcoal-700 disabled:opacity-50',
    danger: 'bg-red-600 text-white hover:bg-red-500 disabled:opacity-50',
  }
  return (
    <button
      type="button"
      className={`inline-flex items-center justify-center gap-2 rounded-lg px-4 py-2 text-sm font-semibold transition disabled:cursor-not-allowed ${styles[variant]} ${className}`}
      {...props}
    />
  )
}

export function Field({ label, children, hint }) {
  return (
    <label className="block space-y-1 text-sm">
      <span className="text-gray-300">{label}</span>
      {children}
      {hint && <span className="block text-xs text-gray-500">{hint}</span>}
    </label>
  )
}

export const inputClass =
  'w-full rounded-lg bg-pitch-950 px-3 py-2 text-white ring-1 ring-charcoal-700 placeholder:text-gray-500 focus:outline-none focus:ring-emerald-500'

export function Pill({ children, tone = 'neutral' }) {
  const tones = {
    neutral: 'bg-charcoal-700 text-gray-200',
    live: 'bg-red-600 text-white',
    sim: 'bg-amber-400/15 text-amber-300 ring-1 ring-amber-400/40',
    real: 'bg-sky-400/15 text-sky-300 ring-1 ring-sky-400/40',
    good: 'bg-emerald-500/15 text-emerald-300 ring-1 ring-emerald-500/40',
    bad: 'bg-red-500/15 text-red-300 ring-1 ring-red-500/40',
  }
  return <span className={`inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-xs font-semibold ${tones[tone]}`}>{children}</span>
}
