import { useState } from 'react'
import { Link } from 'react-router-dom'
import { GoogleSearchLink } from '../components/PlayerOverview.jsx'
import { AsyncBlock, Button, Card, EmptyState, inputClass } from '../components/ui.jsx'
import useAsync from '../hooks/useAsync.js'
import { playerApi } from '../services/api.js'
import { playerSubtitle } from '../utils/players.js'

export default function PlayersPage() {
  const [q, setQ] = useState('')
  const [query, setQuery] = useState('')
  const [page, setPage] = useState(0)
  const { data, loading, error, reload } = useAsync(() => playerApi.search({ q: query || undefined, page, size: 30 }), [query, page])

  return (
    <section className="space-y-4">
      <h1 className="kb-display text-2xl font-bold">Players</h1>
      <form className="flex gap-2" onSubmit={(e) => { e.preventDefault(); setQuery(q.trim()); setPage(0) }}>
        <input aria-label="Search players" className={inputClass} value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search by name, for example Virat Kohli" />
        <Button type="submit">Search</Button>
      </form>
      <Card>
        <AsyncBlock loading={loading} error={error} onRetry={reload}>
          {!data?.content?.length && (
            <>
              <EmptyState>No players found. Check the spelling or try only the surname.</EmptyState>
              {query && <GoogleSearchLink name={query} />}
            </>
          )}
          <ul className="grid gap-2 sm:grid-cols-2 lg:grid-cols-3">
            {data?.content?.map((p) => (
              <li key={p.id}>
                <Link to={`/players/${p.id}`} className="block rounded-lg bg-raised px-3 py-2 hover:ring-1 hover:ring-accent/60">
                  <div className="font-semibold">{p.fullName}</div>
                  <div className="text-xs text-muted">{playerSubtitle(p)}</div>
                </Link>
              </li>
            ))}
          </ul>
          {data?.page?.totalPages > 1 && (
            <div className="mt-3 flex items-center justify-center gap-3">
              <Button variant="ghost" disabled={page === 0} onClick={() => setPage(page - 1)}>Previous</Button>
              <span className="text-sm text-muted">Page {page + 1} of {data.page.totalPages}</span>
              <Button variant="ghost" disabled={page + 1 >= data.page.totalPages} onClick={() => setPage(page + 1)}>Next</Button>
            </div>
          )}
        </AsyncBlock>
      </Card>
    </section>
  )
}
