const STYLES = {
  loading: 'bg-charcoal-700 text-gray-300',
  online: 'bg-emerald-500/15 text-emerald-300 ring-1 ring-emerald-500/40',
  offline: 'bg-red-500/15 text-red-300 ring-1 ring-red-500/40',
}

export default function StatusBadge({ state, children }) {
  return (
    <span className={`inline-flex items-center rounded-full px-3 py-1 text-sm ${STYLES[state]}`}>
      {children}
    </span>
  )
}
