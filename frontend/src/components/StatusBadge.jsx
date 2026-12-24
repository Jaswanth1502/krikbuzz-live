const STYLES = {
  loading: 'bg-raised-2 text-soft',
  online: 'bg-accent/15 text-accent-text ring-1 ring-accent/40',
  offline: 'bg-danger/15 text-danger ring-1 ring-danger/40',
}

export default function StatusBadge({ state, children }) {
  return (
    <span className={`inline-flex items-center rounded-full px-3 py-1 text-sm ${STYLES[state]}`}>
      {children}
    </span>
  )
}
