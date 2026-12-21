import { Link } from 'react-router-dom'
import { ArrowRight, Radio } from 'lucide-react'
import StatusBadge from '../components/StatusBadge.jsx'
import MatchCard from '../components/MatchCard.jsx'
import { AsyncBlock, Card } from '../components/ui.jsx'
import useBackendStatus from '../hooks/useBackendStatus.js'
import useAsync from '../hooks/useAsync.js'
import { matchApi } from '../services/api.js'

export default function HomePage() {
  const { status, info, error } = useBackendStatus()
  const live = useAsync(() => matchApi.list({ status: ['LIVE', 'PAUSED', 'INNINGS_BREAK'], size: 6 }), [])
  const recent = useAsync(() => matchApi.list({ status: 'COMPLETED', size: 3, sort: 'id,desc' }), [])

  return (
    <section className="space-y-6">
      <div className="rounded-2xl bg-gradient-to-br from-pitch-800 to-charcoal-900 p-8 ring-1 ring-charcoal-700">
        <h1 className="flex items-center gap-2 text-3xl font-bold"><Radio className="h-7 w-7 text-emerald-400" />Krikbuzz Live</h1>
        <p className="mt-2 max-w-2xl text-gray-300">
          Ball-by-ball scores, fan predictions, match chat, AI analysis and win probability. Real fixtures come from CricketData;
          demo matches from our simulator are always labelled.
        </p>
        <Link to="/matches" className="mt-4 inline-flex items-center gap-1 font-semibold text-emerald-300">All matches <ArrowRight className="h-4 w-4" /></Link>
      </div>

      <Card title="Live now">
        <AsyncBlock loading={live.loading} error={live.error} onRetry={live.reload} empty={!live.data?.content?.length}
          emptyText="No matches are live right now.">
          <div className="grid gap-3 md:grid-cols-2 lg:grid-cols-3">
            {live.data?.content?.map((m) => <MatchCard key={m.id} match={m} />)}
          </div>
        </AsyncBlock>
      </Card>

      <Card title="Recent results">
        <AsyncBlock loading={recent.loading} error={recent.error} onRetry={recent.reload} empty={!recent.data?.content?.length}
          emptyText="No completed matches yet.">
          <div className="grid gap-3 md:grid-cols-3">
            {recent.data?.content?.map((m) => <MatchCard key={m.id} match={m} />)}
          </div>
        </AsyncBlock>
      </Card>

      <div className="flex items-center gap-3 text-sm">
        <span className="text-gray-400">Backend</span>
        {status === 'loading' && <StatusBadge state="loading">Checking…</StatusBadge>}
        {status === 'online' && <StatusBadge state="online">Online · v{info.version}</StatusBadge>}
        {status === 'offline' && <StatusBadge state="offline">Unreachable ({error})</StatusBadge>}
      </div>
    </section>
  )
}
