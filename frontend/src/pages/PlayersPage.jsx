import { useState } from 'react'
import { Link } from 'react-router-dom'
import { AsyncBlock, Button, Card, inputClass } from '../components/ui.jsx'
import useAsync from '../hooks/useAsync.js'
import { playerApi } from '../services/api.js'

export default function PlayersPage() {
  const [q, setQ] = useState('')
  const [query, setQuery] = useState('')
  const [page, setPage] = useState(0)
  const { data, loading, error, reload } = useAsync(() => playerApi.search({ q: query || undefined, page, size: 30 }), [query, page])

  return (
    <section className="space-y-4">
      <h1 className="text-2xl font-bold">Players</h1>
      <form className="flex gap-2" onSubmit={(e) => { e.preventDefault(); setQuery(q.trim()); setPage(0) }}>
        <input aria-label="Search players" className={inputClass} value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search by name" />
        <Button type="submit">Search</Button>
      </form>
      <Card>
        <AsyncBlock loading={loading} error={error} onRetry={reload} empty={!data?.content?.length} emptyText="No players found.">
          <ul className="grid gap-2 sm:grid-cols-2 lg:grid-cols-3">
            {data?.content?.map((p) => (
              <li key={p.id}>
                <Link to={`/players/${p.id}`} className="block rounded-lg bg-charcoal-800 px-3 py-2 hover:ring-1 hover:ring-emerald-500/60">
                  <div className="font-semibold">{p.fullName}</div>
                  <div className="text-xs text-gray-400">{p.teamShortName ?? 'No team'} · {p.role?.replace('_', ' ').toLowerCase() ?? 'role unknown'}</div>
                </Link>
              </li>
            ))}
          </ul>
          {data?.page?.totalPages > 1 && (
            <div className="mt-3 flex items-center justify-center gap-3">
              <Button variant="ghost" disabled={page === 0} onClick={() => setPage(page - 1)}>Previous</Button>
              <span className="text-sm text-gray-400">Page {page + 1} of {data.page.totalPages}</span>
              <Button variant="ghost" disabled={page + 1 >= data.page.totalPages} onClick={() => setPage(page + 1)}>Next</Button>
            </div>
          )}
        </AsyncBlock>
      </Card>
    </section>
  )
}
