import { useState } from 'react'
import { Link } from 'react-router-dom'
import { AsyncBlock, Button, Card, ErrorState, Field, Pill, inputClass } from '../components/ui.jsx'
import useAsync from '../hooks/useAsync.js'
import { authApi, leaderboardApi, predictionApi } from '../services/api.js'
import { errorMessage } from '../services/apiClient.js'
import { useAuthStore } from '../store/authStore.js'

export default function ProfilePage() {
  const { user, setUser } = useAuthStore()
  const me = useAsync(() => authApi.me(), [])
  const history = useAsync(() => predictionApi.history({ size: 20, sort: 'id,desc' }), [])
  const rank = useAsync(() => leaderboardApi.get({ scope: 'GLOBAL', size: 1 }), [])
  const [name, setName] = useState(user?.displayName ?? '')
  const [msg, setMsg] = useState(null)

  const save = async (e) => {
    e.preventDefault()
    try {
      const u = await authApi.updateMe(name.trim())
      setUser(u)
      setMsg({ ok: true, text: 'Saved.' })
    } catch (err) {
      setMsg({ ok: false, text: errorMessage(err) })
    }
  }

  return (
    <section className="grid gap-4 lg:grid-cols-3">
      <Card title="Profile">
        <AsyncBlock loading={me.loading} error={me.error} onRetry={me.reload}>
          {me.data && (
            <div className="space-y-3 text-sm">
              <p><span className="text-gray-400">Username</span> {me.data.username}</p>
              <p><span className="text-gray-400">Email</span> {me.data.email}</p>
              <p><span className="text-gray-400">Role</span> {me.data.role}</p>
              <p><span className="text-gray-400">Member since</span> {new Date(me.data.createdAt).toLocaleDateString()}</p>
              {rank.data?.me && <p><span className="text-gray-400">Global rank</span> #{rank.data.me.rank} · {rank.data.me.points} pts</p>}
              <form onSubmit={save} className="space-y-2 pt-2">
                <Field label="Display name"><input className={inputClass} value={name} maxLength={100} onChange={(e) => setName(e.target.value)} /></Field>
                <Button type="submit">Save</Button>
                {msg && (msg.ok ? <p className="text-emerald-300">{msg.text}</p> : <ErrorState message={msg.text} />)}
              </form>
            </div>
          )}
        </AsyncBlock>
      </Card>
      <Card title="My predictions" className="lg:col-span-2">
        <AsyncBlock loading={history.loading} error={history.error} onRetry={history.reload} empty={!history.data?.content?.length} emptyText="You haven't made any predictions yet.">
          <table className="w-full text-sm">
            <thead className="text-left text-gray-400"><tr><th>Match</th><th>Type</th><th>Pick</th><th>Status</th><th className="text-right">Points</th></tr></thead>
            <tbody>
              {history.data?.content?.map((p) => (
                <tr key={p.id} className="border-t border-charcoal-800">
                  <td className="py-1.5"><Link to={`/matches/${p.matchId}/predictions`} className="text-emerald-300">#{p.matchId}</Link></td>
                  <td>{p.type.replace(/_/g, ' ').toLowerCase()}</td><td>{p.value}</td>
                  <td><Pill tone={p.status === 'WON' ? 'good' : p.status === 'LOST' ? 'bad' : 'neutral'}>{p.status}</Pill></td>
                  <td className="text-right">{p.pointsAwarded ?? 0}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </AsyncBlock>
      </Card>
    </section>
  )
}
