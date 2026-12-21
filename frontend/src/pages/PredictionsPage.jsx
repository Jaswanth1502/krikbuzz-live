import { useMemo, useState } from 'react'
import { Link } from 'react-router-dom'
import { AsyncBlock, Button, Card, ErrorState, Pill, inputClass } from '../components/ui.jsx'
import { useMatch } from '../context/MatchContext.jsx'
import useAsync from '../hooks/useAsync.js'
import { predictionApi } from '../services/api.js'
import { errorMessage } from '../services/apiClient.js'
import { useAuthStore } from '../store/authStore.js'

const STATUS_TONE = { OPEN: 'neutral', LOCKED: 'neutral', WON: 'good', LOST: 'bad', VOID: 'neutral' }

export default function PredictionsPage() {
  const { match, players, name, teamName } = useMatch()
  const user = useAuthStore((s) => s.user)
  const summary = useAsync(() => predictionApi.summary(match.id), [match.id])
  const mine = useAsync(() => (user ? predictionApi.mine(match.id) : Promise.resolve([])), [match.id, user?.id])
  const [draft, setDraft] = useState({})
  const [msg, setMsg] = useState(null)
  const simulatedOnly = match.source === 'SIMULATED'
  const squad = useMemo(() => Object.values(players).sort((a, b) => a.fullName.localeCompare(b.fullName)), [players])
  const open = summary.data?.open
  const myByType = Object.fromEntries((mine.data ?? []).map((p) => [p.type, p]))

  const types = [
    { type: 'MATCH_WINNER', label: 'Match winner', points: 10, input: 'team' },
    ...(simulatedOnly ? [
      { type: 'TOP_SCORER', label: 'Top scorer', points: 25, input: 'player' },
      { type: 'TOP_WICKET_TAKER', label: 'Top wicket-taker', points: 25, input: 'player' },
      { type: 'FIRST_INNINGS_SCORE', label: 'First-innings score', points: '10–30', input: 'number' },
    ] : []),
  ]

  const valueLabel = (type, value) => {
    if (type === 'MATCH_WINNER') return teamName(Number(value))
    if (type === 'FIRST_INNINGS_SCORE') return `${value} runs`
    return name(Number(value))
  }

  const submit = async (type) => {
    setMsg(null)
    try {
      await predictionApi.submit(match.id, type, String(draft[type]))
      setMsg({ ok: true, text: 'Prediction saved. You can change it until the match starts.' })
      mine.reload()
      summary.reload()
    } catch (e) {
      setMsg({ ok: false, text: errorMessage(e) })
    }
  }

  const votes = summary.data?.matchWinner ?? []
  const total = votes.reduce((s, v) => s + v.votes, 0)

  return (
    <div className="grid gap-4 lg:grid-cols-3">
      <Card title="Your predictions" className="lg:col-span-2">
        {!user ? (
          <p className="text-sm text-gray-300"><Link to="/login" className="text-emerald-300 underline">Log in</Link> to make predictions and climb the leaderboard.</p>
        ) : (
          <AsyncBlock loading={mine.loading || summary.loading} error={mine.error || summary.error} onRetry={() => { mine.reload(); summary.reload() }}>
            <p className="mb-3 text-sm text-gray-400">{open ? 'Predictions are open until the first ball.' : 'Predictions are locked for this match.'}</p>
            <div className="space-y-4">
              {types.map((t) => {
                const current = myByType[t.type]
                return (
                  <div key={t.type} className="flex flex-wrap items-end gap-3 border-b border-charcoal-800 pb-4 last:border-0">
                    <div className="min-w-48 flex-1">
                      <div className="text-sm font-semibold">{t.label} <span className="text-xs font-normal text-gray-400">· {t.points} pts</span></div>
                      {current && (
                        <div className="mt-1 flex items-center gap-2 text-sm text-gray-300">
                          Your pick: {valueLabel(t.type, current.value)} <Pill tone={STATUS_TONE[current.status]}>{current.status}</Pill>
                          {current.pointsAwarded > 0 && <span className="text-emerald-300">+{current.pointsAwarded}</span>}
                        </div>
                      )}
                    </div>
                    {open && (
                      <>
                        {t.input === 'team' && (
                          <select aria-label={t.label} className={`${inputClass} w-56`} value={draft[t.type] ?? ''} onChange={(e) => setDraft({ ...draft, [t.type]: e.target.value })}>
                            <option value="" disabled>Choose a team</option>
                            <option value={match.homeTeam.id}>{match.homeTeam.name}</option>
                            <option value={match.awayTeam.id}>{match.awayTeam.name}</option>
                          </select>
                        )}
                        {t.input === 'player' && (
                          <select aria-label={t.label} className={`${inputClass} w-56`} value={draft[t.type] ?? ''} onChange={(e) => setDraft({ ...draft, [t.type]: e.target.value })}>
                            <option value="" disabled>Choose a player</option>
                            {squad.map((p) => <option key={p.id} value={p.id}>{p.fullName} ({p.teamShortName})</option>)}
                          </select>
                        )}
                        {t.input === 'number' && (
                          <input aria-label={t.label} type="number" min={0} max={500} className={`${inputClass} w-32`} value={draft[t.type] ?? ''} onChange={(e) => setDraft({ ...draft, [t.type]: e.target.value })} />
                        )}
                        <Button disabled={draft[t.type] === undefined || draft[t.type] === ''} onClick={() => submit(t.type)}>{current ? 'Update' : 'Predict'}</Button>
                      </>
                    )}
                  </div>
                )
              })}
            </div>
            {!simulatedOnly && <p className="mt-3 text-xs text-gray-500">Player and score predictions are only offered for simulated matches, because the free CricketData plan has no player statistics to settle them.</p>}
            {msg && (msg.ok ? <p className="mt-3 text-sm text-emerald-300">{msg.text}</p> : <div className="mt-3"><ErrorState message={msg.text} /></div>)}
          </AsyncBlock>
        )}
      </Card>
      <Card title="What fans think">
        <AsyncBlock loading={summary.loading} error={summary.error} empty={!total} emptyText="No winner predictions yet.">
          <ul className="space-y-3 text-sm">
            {votes.map((v) => {
              const pct = Math.round((v.votes / total) * 100)
              return (
                <li key={v.value}>
                  <div className="flex justify-between"><span>{teamName(Number(v.value))}</span><span>{pct}% · {v.votes}</span></div>
                  <div className="mt-1 h-2 rounded-full bg-charcoal-700"><div className="h-2 rounded-full bg-emerald-500" style={{ width: `${pct}%` }} /></div>
                </li>
              )
            })}
          </ul>
        </AsyncBlock>
        <Link to={`/leaderboard?scope=MATCH&ref=${match.id}`} className="mt-4 inline-block text-sm text-emerald-300 underline">Match leaderboard</Link>
      </Card>
    </div>
  )
}
