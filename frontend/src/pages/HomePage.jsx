import StatusBadge from '../components/StatusBadge.jsx'
import useBackendStatus from '../hooks/useBackendStatus.js'

export default function HomePage() {
  const { status, info, error } = useBackendStatus()

  return (
    <section className="space-y-6">
      <div className="rounded-2xl bg-gradient-to-br from-pitch-800 to-charcoal-900 p-8 ring-1 ring-charcoal-700">
        <h1 className="text-3xl font-bold">Krikbuzz Live</h1>
        <p className="mt-2 text-gray-300">Real-time cricket match centre. Live matches arrive in a later stage.</p>
      </div>
      <div className="flex items-center gap-3">
        <span className="text-gray-400">Backend</span>
        {status === 'loading' && <StatusBadge state="loading">Checking…</StatusBadge>}
        {status === 'online' && <StatusBadge state="online">Online · v{info.version}</StatusBadge>}
        {status === 'offline' && <StatusBadge state="offline">Unreachable ({error})</StatusBadge>}
      </div>
    </section>
  )
}
