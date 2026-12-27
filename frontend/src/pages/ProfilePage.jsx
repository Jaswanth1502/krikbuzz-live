import { useState } from 'react'
import { Link } from 'react-router-dom'
import { AsyncBlock, Button, Card, ErrorState, Field, Pill, inputClass } from '../components/ui.jsx'
import useAsync from '../hooks/useAsync.js'
import useLogout from '../hooks/useLogout.js'
import { authApi, leaderboardApi, predictionApi } from '../services/api.js'
import { errorMessage } from '../services/apiClient.js'
import { useAuthStore } from '../store/authStore.js'

const TYPE_LABEL = {
  MATCH_WINNER: 'Winner', TOP_SCORER: 'Top scorer', TOP_WICKET_TAKER: 'Top wickets', FIRST_INNINGS_SCORE: '1st innings',
}

export default function ProfilePage() {
  const { user, setUser } = useAuthStore()
  const me = useAsync(() => authApi.me(), [])
  const history = useAsync(() => predictionApi.history({ size: 20, sort: 'id,desc' }), [])
  const rank = useAsync(() => leaderboardApi.get({ scope: 'GLOBAL', size: 1 }), [])
  const [name, setName] = useState(user?.displayName ?? '')
  const [msg, setMsg] = useState(null)
  const logout = useLogout()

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
              <p><span className="text-muted">Username</span> {me.data.username}</p>
              <p className="[overflow-wrap:anywhere]"><span className="text-muted">Email</span> {me.data.email}</p>
              {me.data.role === 'ADMIN' && <p><span className="text-muted">Role</span> Admin</p>}
              <p><span className="text-muted">Member since</span> {new Date(me.data.createdAt).toLocaleDateString()}</p>
              {rank.data?.me && <p><span className="text-muted">Global rank</span> #{rank.data.me.rank} · {rank.data.me.points} pts</p>}
              <form onSubmit={save} className="space-y-2 pt-2">
                <Field label="Display name"><input className={inputClass} value={name} maxLength={100} onChange={(e) => setName(e.target.value)} /></Field>
                <Button type="submit">Save</Button>
                {msg && (msg.ok ? <p className="text-accent-text">{msg.text}</p> : <ErrorState message={msg.text} />)}
              </form>
              {/* the phone header has no log-out button, so it lives here */}
              <Button variant="ghost" className="w-full md:hidden" onClick={logout}>Log out</Button>
            </div>
          )}
        </AsyncBlock>
      </Card>
      <Card title="My predictions" className="lg:col-span-2">
        <AsyncBlock loading={history.loading} error={history.error} onRetry={history.reload} empty={!history.data?.content?.length} emptyText="You haven't made any predictions yet.">
          <table className="w-full text-sm">
            <thead className="text-left text-muted"><tr><th>Match</th><th>Type</th><th>Pick</th><th>Status</th><th className="text-right">Points</th></tr></thead>
            <tbody>
              {history.data?.content?.map((p) => (
                <tr key={p.id} className="border-t border-line">
                  <td className="py-1.5 pr-2"><Link to={`/matches/${p.matchId}/predictions`} className="text-accent-text">{p.homeTeam} v {p.awayTeam}</Link></td>
                  <td className="pr-2">{TYPE_LABEL[p.type]}</td><td className="pr-2 break-words">{p.valueLabel}</td>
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
