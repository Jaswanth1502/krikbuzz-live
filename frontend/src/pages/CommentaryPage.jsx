import { useEffect, useMemo, useState } from 'react'
import BallChip from '../components/BallChip.jsx'
import { Card, EmptyState } from '../components/ui.jsx'
import { useMatch } from '../context/MatchContext.jsx'
import { aiApi } from '../services/api.js'
import { subscribe } from '../services/liveSocket.js'
import { useAuthStore } from '../store/authStore.js'
import { errorMessage } from '../services/apiClient.js'
import { ballLabel, deliveriesFromEvents, titleCase } from '../utils/cricket.js'

/** Plain factual line built from the stored delivery; no invented colour. */
function describe(b, name) {
  const who = `${name(b.bowlerId)} to ${name(b.strikerId)}`
  let what
  if (b.extrasType === 'WIDE') what = `wide${b.extraRuns > 1 ? `, ${b.extraRuns} runs` : ''}`
  else if (b.extrasType === 'NO_BALL') what = `no-ball${b.batRuns ? `, ${b.batRuns} off the bat` : ''}`
  else if (b.extrasType === 'BYE' || b.extrasType === 'LEG_BYE') what = `${b.extraRuns} ${b.extrasType === 'BYE' ? 'bye' : 'leg bye'}${b.extraRuns === 1 ? '' : 's'}`
  else if (b.batRuns === 4) what = 'FOUR'
  else if (b.batRuns === 6) what = 'SIX'
  else what = b.batRuns === 0 ? 'no run' : `${b.batRuns} run${b.batRuns === 1 ? '' : 's'}`
  if (b.wicketType) what += `, OUT ${titleCase(b.wicketType)} (${name(b.dismissedId)})`
  return `${who}: ${what}`
}

export default function CommentaryPage() {
  const { match, state, events, name } = useMatch()
  const user = useAuthStore((s) => s.user)
  const [ai, setAi] = useState([])
  const [summary, setSummary] = useState({})
  const balls = useMemo(() => deliveriesFromEvents(events).slice().reverse(), [events])
  const aiBySeq = useMemo(() => Object.fromEntries(ai.filter((c) => c.eventSequence).map((c) => [c.eventSequence, c])), [ai])

  useEffect(() => {
    aiApi.commentary(match.id).then(setAi).catch(() => {})
    return subscribe(`/topic/matches/${match.id}/ai`, (c) => setAi((prev) => [c, ...prev]))
  }, [match.id])

  const loadSummary = async (n) => {
    setSummary((s) => ({ ...s, [n]: { loading: true } }))
    try {
      const data = await aiApi.summary(match.id, n)
      setSummary((s) => ({ ...s, [n]: { data } }))
    } catch (e) {
      setSummary((s) => ({ ...s, [n]: { error: errorMessage(e) } }))
    }
  }

  const completed = (state?.innings ?? []).filter((i) => i.completed)

  return (
    <div className="grid gap-4 lg:grid-cols-3">
      <Card title="Ball by ball" className="lg:col-span-2">
        {balls.length ? (
          <ol className="divide-y divide-charcoal-800">
            {balls.map((b, i) => {
              const overEnd = b.legal && b.ball === 6
              return (
                <li key={b.sequence} className="py-2">
                  {overEnd && i > 0 && <div className="mb-2 text-xs uppercase tracking-wide text-gray-500">End of over {b.over + 1} · {b.total}/{b.wickets}</div>}
                  <div className="flex items-start gap-3 text-sm">
                    <span className="w-10 shrink-0 font-mono text-gray-400">{b.over}.{b.ball}</span>
                    <BallChip label={ballLabel(b)} />
                    <div>
                      <p>{describe(b, name)}</p>
                      {aiBySeq[b.sequence] && <p className="mt-1 text-gray-300 italic">{aiBySeq[b.sequence].content}</p>}
                    </div>
                  </div>
                </li>
              )
            })}
          </ol>
        ) : <EmptyState>No deliveries recorded yet{match.source !== 'SIMULATED' ? ' (the free CricketData plan provides score snapshots, not ball-by-ball data)' : ''}.</EmptyState>}
      </Card>
      <Card title="Innings summaries (AI)">
        {completed.length ? completed.map((inn) => (
          <div key={inn.number} className="mb-4 space-y-2 text-sm">
            <div className="font-semibold">Innings {inn.number}</div>
            {summary[inn.number]?.data ? <p>{summary[inn.number].data.content}</p>
              : summary[inn.number]?.error ? <p className="text-red-300">{summary[inn.number].error}</p>
                : (
                  <button type="button" className="text-emerald-300 underline disabled:opacity-50" disabled={summary[inn.number]?.loading}
                    onClick={() => loadSummary(inn.number)}>
                    {summary[inn.number]?.loading ? 'Loading…' : user ? 'Show summary' : 'Show summary (log in to generate a new one)'}
                  </button>
                )}
          </div>
        )) : <p className="text-sm text-gray-400">Summaries appear once an innings is complete.</p>}
      </Card>
    </div>
  )
}
