import { useEffect, useMemo, useState } from 'react'
import BallChip from '../components/BallChip.jsx'
import WatchTogether from '../components/WatchTogether.jsx'
import WinProbabilityBar from '../components/WinProbabilityBar.jsx'
import { Card, EmptyState } from '../components/ui.jsx'
import { useMatch } from '../context/MatchContext.jsx'
import useWinProbability from '../hooks/useWinProbability.js'
import { aiApi } from '../services/api.js'
import { subscribe } from '../services/liveSocket.js'
import { ballLabel, countdownText, deliveriesFromEvents, economy, formatGmtTime, formatMatchDateTime, oversText, snapshotRunRate, strikeRate } from '../utils/cricket.js'

export default function LiveScoreboardPage() {
  const { match, state, events, name } = useMatch()
  const win = useWinProbability(match.id)
  const [ai, setAi] = useState([])
  const balls = useMemo(() => deliveriesFromEvents(events), [events])
  const current = state?.innings?.[state.innings.length - 1]
  const snapLines = state?.snapshot?.lines ?? []

  useEffect(() => {
    aiApi.commentary(match.id).then(setAi).catch(() => {})
    return subscribe(`/topic/matches/${match.id}/ai`, (c) => setAi((prev) => [c, ...prev.filter((p) => p.id !== c.id)].slice(0, 30)))
  }, [match.id])

  if (!state || !current) {
    return (
      <div className="space-y-4">
      <WatchTogether match={match} state={state} />
      <div className="grid gap-4 lg:grid-cols-3">
        <div className="space-y-4 lg:col-span-2">
          {snapLines.length > 0 ? (
            <Card title="Innings summary">
              <div className="overflow-x-auto">
                <table className="w-full text-sm">
                  <thead className="text-left text-muted">
                    <tr>
                      <th className="py-1.5">Innings</th>
                      <th className="text-right">Score</th>
                      <th className="text-right">Overs</th>
                      <th className="text-right">Run Rate</th>
                    </tr>
                  </thead>
                  <tbody>
                    {snapLines.map((l, idx) => (
                      <tr key={idx} className="border-t border-line">
                        <td className="py-2 font-medium">{l.inning}</td>
                        <td className="text-right font-bold tabular-nums">{l.runs}/{l.wickets}</td>
                        <td className="text-right tabular-nums text-soft">{l.overs || '–'}</td>
                        <td className="text-right tabular-nums text-soft">{snapshotRunRate(l.runs, l.overs)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              {state?.snapshot?.statusText && (
                <p className="mt-3 text-sm font-medium text-accent-text">{state.snapshot.statusText}</p>
              )}
              <p className="mt-2 text-xs text-muted">Ball-by-ball commentary is not provided by CricketData for this fixture; innings scores update automatically when the match is live.</p>
            </Card>
          ) : (
            <Card title={match.status === 'SCHEDULED' ? 'Upcoming match' : 'Match status'}>
              <div className="space-y-2 text-sm">
                <p className="font-medium text-soft">
                  {match.status === 'SCHEDULED'
                    ? (match.statusText || 'This match has not started yet.')
                    : 'No ball-by-ball data is available for this match yet.'}
                </p>
                {match.scheduledStart && (
                  <p className="text-muted">
                    Scheduled: <span className="text-ink">{formatMatchDateTime(match.scheduledStart)}</span> ({formatGmtTime(match.scheduledStart)})
                    {match.status === 'SCHEDULED' && countdownText(match.scheduledStart) ? ` · ${countdownText(match.scheduledStart)}` : ''}
                  </p>
                )}
                {match.venue && <p className="text-muted">Venue: <span className="text-ink">{match.venue}</span></p>}
              </div>
            </Card>
          )}
        </div>
        <div className="space-y-4">
          <Card title="Win probability"><WinProbabilityBar data={win.data} match={match} /></Card>
          <Card title="AI commentary">
            {ai.length ? (
              <ul className="space-y-3 text-sm">
                {ai.slice(0, 8).map((c) => <li key={c.id}><span className="text-xs text-accent-text">{c.type}</span><p>{c.content}</p></li>)}
              </ul>
            ) : <p className="text-sm text-muted">No AI commentary for this match (it appears on wickets, boundaries and over ends when Gemini is enabled).</p>}
          </Card>
        </div>
      </div>
      </div>
    )
  }
  const atCrease = [current.strikerId, current.nonStrikerId].filter(Boolean)
  const bowler = current.bowlers?.[current.currentBowlerId]
  const lastWicket = current.fallOfWickets?.[current.fallOfWickets.length - 1]

  return (
    <div className="space-y-4">
    <WatchTogether match={match} state={state} />
    <div className="grid gap-4 lg:grid-cols-3">
      <div className="space-y-4 lg:col-span-2">
        <Card title={`Innings ${current.number} · ${current.runs}/${current.wickets} (${oversText(current.legalBalls)})`}>
          <table className="w-full text-sm">
            <thead className="text-left text-muted"><tr><th>Batter</th><th className="text-right">R</th><th className="text-right">B</th><th className="text-right">4s</th><th className="text-right">6s</th><th className="text-right">SR</th></tr></thead>
            <tbody>
              {atCrease.map((id) => {
                const b = current.batters?.[id] ?? { runs: 0, balls: 0, fours: 0, sixes: 0 }
                return (
                  <tr key={id} className="border-t border-line">
                    <td className="py-1.5">{name(id)}{id === current.strikerId && ' *'}</td>
                    <td className="text-right font-semibold">{b.runs}</td><td className="text-right">{b.balls}</td>
                    <td className="text-right">{b.fours}</td><td className="text-right">{b.sixes}</td><td className="text-right">{strikeRate(b.runs, b.balls)}</td>
                  </tr>
                )
              })}
            </tbody>
          </table>
          {bowler && (
            <p className="mt-3 text-sm text-soft">
              Bowling: <span className="font-semibold">{name(current.currentBowlerId)}</span> {oversText(bowler.legalBalls)}-{bowler.maidens}-{bowler.runsConceded}-{bowler.wickets} · econ {economy(bowler.runsConceded, bowler.legalBalls)}
            </p>
          )}
          {lastWicket && <p className="mt-1 text-xs text-muted">Last wicket: {name(lastWicket.batterId)} at {lastWicket.runs}/{lastWicket.wicket} ({lastWicket.overs} ov)</p>}
        </Card>
        <Card title="Recent deliveries">
          {balls.length ? (
            <div className="flex flex-wrap gap-1.5">
              {balls.slice(-18).map((b) => <span key={b.sequence} title={`${b.over}.${b.ball}`}><BallChip label={ballLabel(b)} /></span>)}
            </div>
          ) : <EmptyState>No deliveries yet.</EmptyState>}
        </Card>
      </div>
      <div className="space-y-4">
        <Card title="Win probability"><WinProbabilityBar data={win.data} match={match} /></Card>
        <Card title="AI commentary">
          {ai.length ? (
            <ul className="space-y-3 text-sm">
              {ai.slice(0, 8).map((c) => <li key={c.id}><span className="text-xs text-accent-text">{c.type}</span><p>{c.content}</p></li>)}
            </ul>
          ) : <p className="text-sm text-muted">No AI commentary for this match (it appears on wickets, boundaries and over ends when Gemini is enabled).</p>}
        </Card>
      </div>
    </div>
    </div>
  )
}
