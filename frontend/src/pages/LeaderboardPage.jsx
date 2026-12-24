import { useSearchParams } from 'react-router-dom'
import { Trophy } from 'lucide-react'
import { AsyncBlock, Button, Card } from '../components/ui.jsx'
import useAsync from '../hooks/useAsync.js'
import { leaderboardApi } from '../services/api.js'
import { useAuthStore } from '../store/authStore.js'

export default function LeaderboardPage() {
  const [params, setParams] = useSearchParams()
  const scope = params.get('scope') || 'GLOBAL'
  const ref = params.get('ref') || undefined
  const page = Number(params.get('page') || 0)
  const user = useAuthStore((s) => s.user)
  const { data, loading, error, reload } = useAsync(() => leaderboardApi.get({ scope, ref, page, size: 25 }), [scope, ref, page, user?.id])
  const pages = data ? Math.ceil(data.totalEntries / data.size) : 0

  return (
    <section className="space-y-4">
      <h1 className="kb-display flex items-center gap-2 text-2xl font-bold"><Trophy className="h-6 w-6 text-accent-text" />Leaderboard</h1>
      <p className="text-sm text-muted">{scope === 'GLOBAL' ? 'All matches' : `${scope.toLowerCase()} #${ref}`} · points from settled predictions. Ties share a rank.</p>
      {data?.me && (
        <div className="kb-card bg-raised p-4 text-sm ring-1 ring-line">
          You are <span className="font-bold">#{data.me.rank}</span> with {data.me.points} points ({data.me.correct}/{data.me.total} correct).
        </div>
      )}
      <Card>
        <AsyncBlock loading={loading} error={error} onRetry={reload} empty={!data?.rows?.length} emptyText="No settled predictions yet.">
          <table className="w-full text-sm">
            <thead className="text-left text-muted"><tr><th className="py-1">Rank</th><th>Fan</th><th className="text-right">Points</th><th className="text-right">Correct</th></tr></thead>
            <tbody>
              {data?.rows?.map((r) => (
                <tr key={r.userId} className={`border-t border-line ${r.userId === user?.id ? 'text-accent-text' : ''}`}>
                  <td className="py-2 font-mono">{r.rank}</td><td>{r.displayName || r.username}</td>
                  <td className="text-right font-semibold">{r.points}</td><td className="text-right">{r.correct}/{r.total}</td>
                </tr>
              ))}
            </tbody>
          </table>
          {pages > 1 && (
            <div className="mt-3 flex items-center justify-center gap-3">
              <Button variant="ghost" disabled={page === 0} onClick={() => setParams({ scope, ...(ref ? { ref } : {}), page: page - 1 })}>Previous</Button>
              <span className="text-sm text-muted">Page {page + 1} of {pages}</span>
              <Button variant="ghost" disabled={page + 1 >= pages} onClick={() => setParams({ scope, ...(ref ? { ref } : {}), page: page + 1 })}>Next</Button>
            </div>
          )}
        </AsyncBlock>
      </Card>
    </section>
  )
}
