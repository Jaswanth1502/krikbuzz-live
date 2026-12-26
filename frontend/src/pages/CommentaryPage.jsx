import { useEffect, useMemo, useState } from 'react'
import BallChip from '../components/BallChip.jsx'
import { Card, EmptyState } from '../components/ui.jsx'
import { useMatch } from '../context/MatchContext.jsx'
import { aiApi } from '../services/api.js'
import { subscribe } from '../services/liveSocket.js'
import { useAuthStore } from '../store/authStore.js'
import { errorMessage } from '../services/apiClient.js'
import { ballLabel, deliveriesFromEvents, parsePayload, resolveSnapshotLines, snapshotRunRate, titleCase } from '../utils/cricket.js'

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
  const snapshots = useMemo(
    () => events
      .filter((e) => e.type === 'SCORE_SNAPSHOT')
      .map((e) => ({ sequence: e.sequence, occurredAt: e.occurredAt, ...parsePayload(e) }))
      .reverse(),
    [events],
  )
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
  const snapshotInnings = useMemo(
    () => (completed.length ? [] : resolveSnapshotLines(match, state?.snapshot?.lines ?? [])),
    [completed.length, match, state?.snapshot?.lines],
  )

  return (
    <div className="grid gap-4 lg:grid-cols-3">
      <Card title={balls.length ? 'Ball by ball' : 'Live score updates'} className="lg:col-span-2">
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
        ) : snapshots.length ? (
          <div className="space-y-4">
            {ai.length > 0 && (
              <div className="space-y-2 border-b border-line pb-3">
                <div className="text-xs font-semibold uppercase tracking-wide text-accent-text">AI commentary</div>
                {ai.slice(0, 6).map((c) => (
                  <p key={c.id} className="text-sm text-soft italic">{c.content}</p>
                ))}
              </div>
            )}
            <ol className="divide-y divide-line">
              {snapshots.map((snap) => {
                const lines = resolveSnapshotLines(match, snap.lines ?? [])
                const ts = snap.capturedAt || snap.occurredAt
                return (
                  <li key={snap.sequence} className="py-3 text-sm">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <span className="font-semibold text-ink">
                        {snap.statusText || 'Score update'}
                      </span>
                      {ts && (
                        <span className="font-mono text-xs text-muted">
                          {new Date(ts).toLocaleTimeString()}
                        </span>
                      )}
                    </div>
                    {lines.length > 0 && (
                      <div className="mt-1.5 flex flex-wrap gap-x-4 gap-y-1 text-xs text-soft">
                        {lines.map((l, idx) => (
                          <span key={idx} className="tabular-nums">
                            <span className="font-medium text-ink">{l.displayLabel}</span>: {l.runs}/{l.wickets}
                            {l.overs ? ` (${l.overs} ov, RR ${snapshotRunRate(l.runs, l.overs)})` : ''}
                          </span>
                        ))}
                      </div>
                    )}
                  </li>
                )
              })}
            </ol>
            <p className="text-xs text-muted">
              CricketData's free plan (100 hits/day) delivers periodic score snapshots rather than ball-by-ball commentary. For live ball-by-ball updates, start a demo match in Admin → Simulator.
            </p>
          </div>
        ) : <EmptyState>No deliveries recorded yet{match.source !== 'SIMULATED' ? ' (the free CricketData plan provides score snapshots, not ball-by-ball data)' : ''}.</EmptyState>}
      </Card>
      <Card title="Innings summaries (AI)">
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
        )) : snapshotInnings.length > 0 ? (
          <div className="space-y-3 text-sm">
            {snapshotInnings.map((inn, idx) => (
              <div key={idx} className="rounded-lg bg-raised p-3 ring-1 ring-line">
                <div className="font-semibold">{inn.displayLabel}</div>
                <div className="mt-0.5 tabular-nums text-soft">
                  {inn.runs}/{inn.wickets}{inn.overs ? ` (${inn.overs} ov · RR ${snapshotRunRate(inn.runs, inn.overs)})` : ''}
                </div>
              </div>
            ))}
            <p className="text-xs text-muted">
              AI prose innings summaries require ball-by-ball innings completion events. Use <strong>Ask the Match</strong> or <strong>Analytics → AI insights</strong> for instant Gemini analysis on this real match.
            </p>
          </div>
        ) : <p className="text-sm text-muted">Summaries appear once an innings is complete.</p>}
      </Card>
    </div>
  )
}
