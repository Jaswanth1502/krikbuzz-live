import { useState } from 'react'
import MatchCard from '../components/MatchCard.jsx'
import { AsyncBlock, Button } from '../components/ui.jsx'
import useAsync from '../hooks/useAsync.js'
import { matchApi } from '../services/api.js'

const FILTERS = {
  live: { label: 'Live', status: ['LIVE', 'PAUSED', 'INNINGS_BREAK'] },
  upcoming: { label: 'Upcoming', status: ['SCHEDULED'] },
  completed: { label: 'Results', status: ['COMPLETED', 'ABANDONED'] },
  all: { label: 'All', status: undefined },
}

export default function LiveMatchesPage() {
  const [filter, setFilter] = useState('live')
  const [source, setSource] = useState('')
  const [page, setPage] = useState(0)
  const { data, loading, error, reload } = useAsync(
    () => matchApi.list({ status: FILTERS[filter].status, source: source || undefined, page, size: 12, sort: 'id,desc' }),
    [filter, source, page],
  )

  return (
    <section className="space-y-4">
      <h1 className="text-2xl font-bold">Matches</h1>
      <div className="flex flex-wrap items-center gap-2">
        {Object.entries(FILTERS).map(([k, f]) => (
          <button key={k} type="button" onClick={() => { setFilter(k); setPage(0) }}
            className={`rounded-full px-3 py-1 text-sm ${filter === k ? 'bg-emerald-500 text-pitch-950' : 'bg-charcoal-800 text-gray-300'}`}>
            {f.label}
          </button>
        ))}
        <select aria-label="Data source" value={source} onChange={(e) => { setSource(e.target.value); setPage(0) }}
          className="ml-auto rounded-lg bg-charcoal-800 px-3 py-1.5 text-sm ring-1 ring-charcoal-700">
          <option value="">All sources</option>
          <option value="CRICKETDATA">Real (CricketData)</option>
          <option value="SIMULATED">Simulated</option>
        </select>
      </div>
      <AsyncBlock loading={loading} error={error} onRetry={reload} empty={!data?.content?.length} emptyText="No matches match this filter.">
        <div className="grid gap-3 md:grid-cols-2 lg:grid-cols-3">
          {data?.content?.map((m) => <MatchCard key={m.id} match={m} />)}
        </div>
        {data?.page?.totalPages > 1 && (
          <div className="flex items-center justify-center gap-3 pt-2">
            <Button variant="ghost" disabled={page === 0} onClick={() => setPage(page - 1)}>Previous</Button>
            <span className="text-sm text-gray-400">Page {page + 1} of {data.page.totalPages}</span>
            <Button variant="ghost" disabled={page + 1 >= data.page.totalPages} onClick={() => setPage(page + 1)}>Next</Button>
          </div>
        )}
      </AsyncBlock>
    </section>
  )
}
