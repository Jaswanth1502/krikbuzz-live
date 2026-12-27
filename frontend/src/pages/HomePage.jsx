import { Link } from 'react-router-dom'
import { ArrowRight } from 'lucide-react'
import FreeStreams from '../components/FreeStreams.jsx'
import MatchCard from '../components/MatchCard.jsx'
import { AsyncBlock, Card } from '../components/ui.jsx'
import useAsync from '../hooks/useAsync.js'
import useVisibleInterval from '../hooks/useVisibleInterval.js'
import { matchApi } from '../services/api.js'
import { isResultAwaited } from '../utils/cricket.js'

const REFRESH_INTERVAL_MS = 60_000

export default function HomePage() {
  const live = useAsync(() => matchApi.list({ status: ['LIVE', 'PAUSED', 'INNINGS_BREAK'], size: 6, liveFirst: true }), [])
  const upcoming = useAsync(() => matchApi.list({ status: ['SCHEDULED'], size: 6, liveFirst: true }), [])
  const recent = useAsync(() => matchApi.list({ status: ['COMPLETED', 'ABANDONED'], size: 6, liveFirst: true }), [])

  const upcomingMatches = upcoming.data?.content?.filter((m) => !isResultAwaited(m)) ?? []

  useVisibleInterval(() => {
    live.refresh()
    upcoming.refresh()
    recent.refresh()
  }, REFRESH_INTERVAL_MS)

  return (
    <section className="space-y-6">
      <div className="kb-card border-l-4 border-accent bg-panel p-6 ring-1 ring-line md:p-10">
        <p className="text-xs font-semibold uppercase tracking-[0.25em] text-accent-text">Krikbuzz Live</p>
        <h1 className="kb-display mt-2 text-4xl leading-none md:text-6xl">Every ball. Live.</h1>
        <p className="mt-2 max-w-2xl text-soft">
          Ball-by-ball scores, fan predictions, match chat, AI analysis and win probability. Real fixtures come from CricketData;
          demo matches from our simulator are always labelled.
        </p>
        <Link to="/matches" className="mt-4 inline-flex items-center gap-1 font-semibold text-accent-text">All matches <ArrowRight className="h-4 w-4" /></Link>
      </div>

      <FreeStreams />

      <Card title="Live now">
        <AsyncBlock loading={live.loading} error={live.error} onRetry={live.reload} empty={!live.data?.content?.length}
          emptyText="No matches are live right now.">
          <div className="grid grid-cols-1 gap-3 md:grid-cols-2 lg:grid-cols-3">
            {live.data?.content?.map((m) => <MatchCard key={m.id} match={m} />)}
          </div>
        </AsyncBlock>
      </Card>

      <Card title="Upcoming matches">
        <AsyncBlock loading={upcoming.loading} error={upcoming.error} onRetry={upcoming.reload} empty={!upcomingMatches.length}
          emptyText="No upcoming matches scheduled yet.">
          <div className="grid grid-cols-1 gap-3 md:grid-cols-2 lg:grid-cols-3">
            {upcomingMatches.map((m) => <MatchCard key={m.id} match={m} />)}
          </div>
        </AsyncBlock>
      </Card>

      <Card title="Recent results">
        <AsyncBlock loading={recent.loading} error={recent.error} onRetry={recent.reload} empty={!recent.data?.content?.length}
          emptyText="No completed matches yet.">
          <div className="grid grid-cols-1 gap-3 md:grid-cols-2 lg:grid-cols-3">
            {recent.data?.content?.map((m) => <MatchCard key={m.id} match={m} />)}
          </div>
        </AsyncBlock>
      </Card>
    </section>
  )
}
