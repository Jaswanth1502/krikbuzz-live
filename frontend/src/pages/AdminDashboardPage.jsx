import { useState } from 'react'
import { Link } from 'react-router-dom'
import { AsyncBlock, Button, Card, ErrorState, Pill } from '../components/ui.jsx'
import useAsync from '../hooks/useAsync.js'
import { adminApi, aiApi } from '../services/api.js'
import { errorMessage } from '../services/apiClient.js'

export default function AdminDashboardPage() {
  const users = useAsync(() => adminApi.users({ size: 10, sort: 'id,desc' }), [])
  const flagged = useAsync(() => adminApi.flaggedChat(), [])
  const cd = useAsync(() => adminApi.cricketData(), [])
  const ai = useAsync(() => aiApi.status(), [])
  const [sync, setSync] = useState(null)
  const [chatError, setChatError] = useState(null)

  const runSync = async () => {
    setSync({ loading: true })
    try {
      setSync({ data: await adminApi.syncCricketData() })
      cd.reload()
    } catch (e) {
      setSync({ error: errorMessage(e) })
    }
  }

  const moderate = async (id, action) => {
    setChatError(null)
    try {
      if (action === 'hide') await adminApi.hideMessage(id, 'Removed by moderator')
      else await adminApi.approveMessage(id)
      flagged.refresh()
    } catch (e) {
      setChatError(errorMessage(e))
    }
  }

  return (
    <section className="space-y-4">
      <div className="flex items-center justify-between">
        <h1 className="kb-display text-2xl font-bold">Admin dashboard</h1>
        <Link to="/admin/simulator" className="rounded-lg bg-accent px-4 py-2 text-sm font-semibold text-on-accent">Demo simulator</Link>
      </div>
      <div className="grid gap-4 lg:grid-cols-2">
        <Card title="CricketData (real matches)">
          <AsyncBlock loading={cd.loading} error={cd.error} onRetry={cd.reload}>
            {cd.data && (
              <div className="space-y-2 text-sm">
                <p>{cd.data.configured ? <Pill tone="good">API key configured</Pill> : <Pill tone="bad">No API key (set CRICKETDATA_API_KEY)</Pill>}
                  {' '}<Pill>{cd.data.pollingEnabled ? 'Polling on' : 'Polling off'}</Pill></p>
                <p>Requests today: {cd.data.usageToday?.requestsMade ?? 0} of {cd.data.dailyLimit} ({cd.data.automaticBudget} for automatic polling)</p>
                {cd.data.usageToday?.providerHitsToday != null && <p>Provider reports {cd.data.usageToday.providerHitsToday}/{cd.data.usageToday.providerHitsLimit} hits</p>}
                {cd.data.scorecards && <p>Scorecard refreshes left today: {cd.data.scorecards.refreshesLeft}. CricketData charges {cd.data.scorecards.cost} requests for each one.</p>}
                <Button variant="ghost" onClick={runSync} disabled={!cd.data.configured || sync?.loading}>{sync?.loading ? 'Syncing…' : 'Sync current matches now'}</Button>
                {sync?.data && <p className="text-accent-text">Received {sync.data.received}, created {sync.data.created}, updated {sync.data.updated}, skipped {sync.data.skipped}.</p>}
                {sync?.error && <ErrorState message={sync.error} />}
              </div>
            )}
          </AsyncBlock>
        </Card>
        <Card title="AI (Gemini)">
          <AsyncBlock loading={ai.loading} error={ai.error}>
            {ai.data && (
              <div className="space-y-1 text-sm">
                <p>{ai.data.configured ? <Pill tone="good">Configured · {ai.data.model}</Pill> : <Pill tone="bad">Not configured (set GEMINI_API_KEY)</Pill>}</p>
                <p>Automatic commentary: {ai.data.commentaryEnabled ? 'on' : 'off'} · AI moderation: {ai.data.moderationEnabled ? 'on' : 'off'}</p>
              </div>
            )}
          </AsyncBlock>
        </Card>
      </div>
      <Card title="Flagged chat messages">
        {chatError && <ErrorState message={chatError} />}
        <AsyncBlock loading={flagged.loading} error={flagged.error} onRetry={flagged.reload} empty={!flagged.data?.length} emptyText="Nothing waiting for review.">
          <ul className="divide-y divide-line text-sm">
            {flagged.data?.map((m) => (
              <li key={m.id} className="flex flex-wrap items-center gap-3 py-2">
                <div className="min-w-0 flex-1">
                  <p className="[overflow-wrap:anywhere]">{m.content}</p>
                  <p className="text-xs text-muted">{m.username} · match #{m.matchId} · {m.moderationReason}</p>
                </div>
                <Button variant="ghost" onClick={() => moderate(m.id, 'approve')}>Approve</Button>
                <Button variant="danger" onClick={() => moderate(m.id, 'hide')}>Hide</Button>
              </li>
            ))}
          </ul>
        </AsyncBlock>
      </Card>
      <Card title="Newest users">
        <AsyncBlock loading={users.loading} error={users.error} onRetry={users.reload} empty={!users.data?.content?.length}>
          <table className="w-full text-sm">
            <thead className="text-left text-muted"><tr><th>User</th><th>Email</th><th>Role</th><th>Joined</th></tr></thead>
            <tbody>
              {users.data?.content?.map((u) => (
                <tr key={u.id} className="border-t border-line">
                  <td className="py-1.5 pr-2 [overflow-wrap:anywhere]">{u.displayName || u.username}</td><td className="pr-2 [overflow-wrap:anywhere]">{u.email}</td><td>{u.role}</td><td>{new Date(u.createdAt).toLocaleDateString()}</td>
                </tr>
              ))}
            </tbody>
          </table>
          <p className="mt-2 text-xs text-faint">{users.data?.page?.totalElements} users in total</p>
        </AsyncBlock>
      </Card>
    </section>
  )
}
