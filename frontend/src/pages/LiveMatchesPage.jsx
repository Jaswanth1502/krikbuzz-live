import { useState } from 'react'
import { Search } from 'lucide-react'
import MatchCard from '../components/MatchCard.jsx'
import { AsyncBlock, Button } from '../components/ui.jsx'
import useAsync from '../hooks/useAsync.js'
import { matchApi } from '../services/api.js'

const FILTERS = {
  all: { label: 'All', status: undefined, sort: 'scheduledStart,desc' },
  live: { label: 'Live', status: ['LIVE', 'PAUSED', 'INNINGS_BREAK'], sort: 'scheduledStart,desc' },
  upcoming: { label: 'Upcoming', status: ['SCHEDULED'], sort: 'scheduledStart,asc' },
  completed: { label: 'Results', status: ['COMPLETED', 'ABANDONED'], sort: 'scheduledStart,desc' },
}

const FORMATS = [
  { value: '', label: 'All formats' },
  { value: 'T20', label: 'T20 / T20I' },
  { value: 'ODI', label: 'ODI' },
  { value: 'TEST', label: 'Test' },
  { value: 'CUSTOM', label: 'Other' },
]

export default function LiveMatchesPage() {
  const [filter, setFilter] = useState('all')
  const [format, setFormat] = useState('')
  const [source, setSource] = useState('')
  const [search, setSearch] = useState('')
  const [query, setQuery] = useState('')
  const [page, setPage] = useState(0)

  const { data, loading, error, reload } = useAsync(
    () => matchApi.list({
      status: FILTERS[filter].status,
      format: format || undefined,
      source: source || undefined,
      q: query || undefined,
      page,
      size: 18,
      sort: FILTERS[filter].sort,
    }),
    [filter, format, source, query, page],
  )

  const onSearchSubmit = (e) => {
    e.preventDefault()
    setQuery(search.trim())
    setPage(0)
  }

  return (
    <section className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="kb-display text-2xl font-bold">Matches</h1>
        <form onSubmit={onSearchSubmit} className="flex w-full gap-2 sm:w-auto">
          <div className="relative flex-1 sm:w-64">
            <Search className="pointer-events-none absolute left-2.5 top-2 h-4 w-4 text-muted" aria-hidden="true" />
            <input
              type="search"
              value={search}
              onChange={(e) => {
                setSearch(e.target.value)
                if (!e.target.value.trim()) { setQuery(''); setPage(0) }
              }}
              placeholder="Search team, series, venue…"
              className="w-full rounded-lg bg-raised py-1.5 pl-8 pr-3 text-sm ring-1 ring-line-strong focus:outline-none focus:ring-accent"
            />
          </div>
          <Button type="submit" variant="ghost">Search</Button>
        </form>
      </div>

      <div className="flex flex-wrap items-center gap-2">
        {Object.entries(FILTERS).map(([k, f]) => (
          <button key={k} type="button" onClick={() => { setFilter(k); setPage(0) }}
            className={`rounded-full px-3.5 py-1 text-sm font-medium ${filter === k ? 'bg-accent text-on-accent' : 'bg-raised text-soft hover:bg-raised-2'}`}>
            {f.label}
          </button>
        ))}

        <div className="ml-auto flex flex-wrap items-center gap-2">
          <select aria-label="Format" value={format} onChange={(e) => { setFormat(e.target.value); setPage(0) }}
            className="rounded-lg bg-raised px-3 py-1.5 text-sm ring-1 ring-line-strong">
            {FORMATS.map((f) => <option key={f.value} value={f.value}>{f.label}</option>)}
          </select>
          <select aria-label="Data source" value={source} onChange={(e) => { setSource(e.target.value); setPage(0) }}
            className="rounded-lg bg-raised px-3 py-1.5 text-sm ring-1 ring-line-strong">
            <option value="">All sources</option>
            <option value="CRICKETDATA">Real (CricketData)</option>
            <option value="SIMULATED">Simulated</option>
          </select>
        </div>
      </div>

      <AsyncBlock loading={loading} error={error} onRetry={reload} empty={!data?.content?.length} emptyText="No matches match this filter.">
        <div className="grid gap-3 md:grid-cols-2 lg:grid-cols-3">
          {data?.content?.map((m) => <MatchCard key={m.id} match={m} />)}
        </div>
        {data?.page?.totalPages > 1 && (
          <div className="flex items-center justify-center gap-3 pt-2">
            <Button variant="ghost" disabled={page === 0} onClick={() => setPage(page - 1)}>Previous</Button>
            <span className="text-sm text-muted">Page {page + 1} of {data.page.totalPages}</span>
            <Button variant="ghost" disabled={page + 1 >= data.page.totalPages} onClick={() => setPage(page + 1)}>Next</Button>
          </div>
        )}
      </AsyncBlock>
    </section>
  )
}
