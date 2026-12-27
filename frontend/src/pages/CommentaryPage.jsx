import { useEffect, useMemo, useState } from 'react'
import { Link } from 'react-router-dom'
import BallChip from '../components/BallChip.jsx'
import { Card, EmptyState } from '../components/ui.jsx'
import { useMatch } from '../context/MatchContext.jsx'
import { aiApi } from '../services/api.js'
import { subscribe } from '../services/liveSocket.js'
import { useAuthStore } from '../store/authStore.js'
import { errorMessage } from '../services/apiClient.js'
import { ballLabel, deliveriesFromEvents, runRate, titleCase } from '../utils/cricket.js'
import { ballsText, inningsStretches, snapshotFeed, snapshotInnings } from '../utils/snapshots.js'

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
  const updates = useMemo(() => snapshotFeed(match, events), [match, events])
  const updateInnings = useMemo(() => snapshotInnings(match, events), [match, events])
  const aiBySeq = useMemo(() => Object.fromEntries(ai.filter((c) => c.eventSequence).map((c) => [c.eventSequence, c])), [ai])

  useEffect(() => {
    aiApi.commentary(match.id).then(setAi).catch(() => {})
    return subscribe(`/topic/matches/${match.id}/ai`, (c) => setAi((prev) => [c, ...prev.filter((p) => p.id !== c.id)]))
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
      <Card title={balls.length ? 'Ball by ball' : match.source === 'SIMULATED' ? 'Ball by ball' : 'Match updates'} className="lg:col-span-2">
        {balls.length ? (
          <ol className="divide-y divide-line">
            {balls.map((b, i) => {
              const overEnd = b.legal && b.ball === 6
              return (
                <li key={b.sequence} className="py-2">
                  {overEnd && i > 0 && <div className="mb-2 text-xs uppercase tracking-wide text-faint">End of over {b.over + 1} · {b.total}/{b.wickets}</div>}
                  <div className="flex items-start gap-3 text-sm">
                    <span className="w-10 shrink-0 font-mono text-muted">{b.over}.{b.ball}</span>
                    <BallChip label={ballLabel(b)} />
                    <div>
                      <p>{describe(b, name)}</p>
                      {aiBySeq[b.sequence] && <p className="mt-1 text-soft italic">{aiBySeq[b.sequence].content}</p>}
                    </div>
                  </div>
                </li>
              )
            })}
          </ol>
        ) : updates.length ? (
          <div className="space-y-4">
            {ai.length > 0 && (
              <div className="space-y-2 border-b border-line pb-3">
                <div className="text-xs font-semibold uppercase tracking-wide text-accent-text">AI commentary</div>
                {ai.slice(0, 6).map((c) => <p key={c.id} className="text-sm text-soft italic">{c.content}</p>)}
              </div>
            )}
            {match.status === 'COMPLETED' && match.resultText && <p className="text-sm font-semibold text-accent-text">{match.resultText}</p>}
            <ol className="divide-y divide-line">
              {updates.map((u) => (
                <li key={u.key} className="py-2.5">
                  {u.inningsEnd && <div className="mb-2 text-xs uppercase tracking-wide text-faint">{u.inningsEnd}</div>}
                  <div className="flex items-start gap-3 text-sm">
                    <span className="w-10 shrink-0 pt-1 font-mono text-muted">{u.over}</span>
                    {u.chip && <span className="flex w-10 shrink-0 justify-center"><BallChip label={u.chip} /></span>}
                    <div className="min-w-0 flex-1">
                      <p className="font-semibold">{u.headline}</p>
                      {u.details && <p className="mt-0.5 text-soft">{u.details}</p>}
                    </div>
                    {u.at && <time className="shrink-0 pt-0.5 text-xs text-muted" dateTime={u.at}>{new Date(u.at).toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' })}</time>}
                  </div>
                </li>
              ))}
            </ol>
            <p className="text-xs text-faint">Written from CricketData score updates, which arrive every few minutes. Ball-by-ball text is available for demo matches.</p>
          </div>
        ) : <EmptyState>{match.source === 'SIMULATED' ? 'No deliveries recorded yet.' : 'Updates appear here once the match starts.'}</EmptyState>}
      </Card>
      <Card title={updateInnings.length ? 'Innings summary' : 'Innings summaries (AI)'}>
        {completed.length ? completed.map((inn) => (
          <div key={inn.number} className="mb-4 space-y-2 text-sm">
            <div className="font-semibold">Innings {inn.number}</div>
            {summary[inn.number]?.data ? <p>{summary[inn.number].data.content}</p>
              : summary[inn.number]?.error ? <p className="text-danger">{summary[inn.number].error}</p>
                : (
                  <button type="button" className="text-accent-text underline disabled:opacity-50" disabled={summary[inn.number]?.loading}
                    onClick={() => loadSummary(inn.number)}>
                    {summary[inn.number]?.loading ? 'Loading…' : user ? 'Show summary' : 'Show summary (log in to generate a new one)'}
                  </button>
                )}
          </div>
        )) : updateInnings.length > 0 ? (
          <div className="space-y-3 text-sm">
            {updateInnings.map((inn) => {
              const last = inn.points[inn.points.length - 1]
              const stretches = inningsStretches(inn)
              return (
                <div key={inn.key} className="rounded-lg bg-raised p-3 ring-1 ring-line">
                  <div className="font-semibold">{inn.team.name}{inn.num > 1 ? ' (2nd innings)' : ''}</div>
                  <div className="mt-0.5 tabular-nums text-soft">
                    {last.runs}/{last.wickets} ({ballsText(last.balls)} ov · RR {runRate(last.runs, last.balls)})
                  </div>
                  {stretches && (
                    <dl className="mt-2 space-y-1 text-xs">
                      <div><dt className="inline text-muted">Fastest scoring: </dt><dd className="inline">{stretches.fastest}</dd></div>
                      <div><dt className="inline text-muted">Slowest scoring: </dt><dd className="inline">{stretches.slowest}</dd></div>
                    </dl>
                  )}
                </div>
              )
            })}
            <Link to={`/matches/${match.id}/analytics`} className="inline-block text-accent-text underline">See charts and AI insights</Link>
          </div>
        ) : <p className="text-sm text-muted">Summaries appear once an innings is complete.</p>}
      </Card>
    </div>
  )
}
