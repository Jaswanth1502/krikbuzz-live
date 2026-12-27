import { useEffect, useMemo, useState } from 'react'
import { Link } from 'react-router-dom'
import BallChip from '../components/BallChip.jsx'
import WatchTogether from '../components/WatchTogether.jsx'
import WinProbabilityBar from '../components/WinProbabilityBar.jsx'
import { Card, EmptyState } from '../components/ui.jsx'
import { useMatch } from '../context/MatchContext.jsx'
import useWinProbability from '../hooks/useWinProbability.js'
import { aiApi } from '../services/api.js'
import { subscribe } from '../services/liveSocket.js'
import { ballLabel, countdownText, deliveriesFromEvents, economy, formatGmtTime, formatMatchDateTime, oversText, snapshotRunRate, strikeRate, titleCase } from '../utils/cricket.js'
import { scorecardInnings } from '../utils/snapshots.js'

export default function LiveScoreboardPage() {
  const { match, state, events, name, teamName } = useMatch()
  const win = useWinProbability(match.id)
  const [ai, setAi] = useState([])
  const balls = useMemo(() => deliveriesFromEvents(events), [events])
  const current = state?.innings?.[state.innings.length - 1]

  useEffect(() => {
    aiApi.commentary(match.id).then(setAi).catch(() => {})
    return subscribe(`/topic/matches/${match.id}/ai`, (c) => setAi((prev) => [c, ...prev.filter((p) => p.id !== c.id)].slice(0, 30)))
  }, [match.id])

  const aside = (
    <>
      <Card title="Win probability"><WinProbabilityBar data={win.data} match={match} /></Card>
      <Card title="AI commentary">
        {ai.length ? (
          <ul className="space-y-3 text-sm">
            {ai.slice(0, 8).map((c) => <li key={c.id}><span className="text-xs text-accent-text">{titleCase(c.type)}</span><p>{c.content}</p></li>)}
          </ul>
        ) : <p className="text-sm text-muted">No AI commentary for this match yet.</p>}
      </Card>
    </>
  )

  if (!state || !current) {
    const lines = scorecardInnings(match, state?.snapshot?.lines ?? [], events)
    return (
      <WatchTogether match={match} state={state} aside={aside}>
        {lines.length > 0 ? (
          <Card title="Innings summary">
            <table className="w-full text-sm">
              <thead className="text-left text-muted">
                <tr><th className="py-1.5">Innings</th><th className="px-2 text-right">Score</th><th className="px-2 text-right">Overs</th><th className="text-right">Run rate</th></tr>
              </thead>
              <tbody>
                {lines.map((l) => (
                  <tr key={l.title} className="border-t border-line">
                    <td className="py-2 font-medium">{l.title}</td>
                    <td className="px-2 text-right font-bold tabular-nums">{l.runs}/{l.wickets}</td>
                    <td className="px-2 text-right tabular-nums text-soft">{l.overs || '–'}</td>
                    <td className="text-right tabular-nums text-soft">{snapshotRunRate(l.runs, l.overs)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            <p className="mt-3 text-xs text-muted">CricketData does not send ball-by-ball details for this match. The score updates by itself while the match is live.</p>
          </Card>
        ) : (
          <Card title={match.status === 'SCHEDULED' ? 'Upcoming match' : 'Match status'}>
            <div className="space-y-2 text-sm">
              <p className="font-medium text-soft">
                {match.status === 'SCHEDULED' ? 'This match has not started yet.' : 'No scores are available for this match yet.'}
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
      </WatchTogether>
    )
  }

  const atCrease = current.completed ? [] : [current.strikerId, current.nonStrikerId].filter(Boolean)
  const bowler = current.completed ? null : current.bowlers?.[current.currentBowlerId]
  const lastWicket = current.fallOfWickets?.[current.fallOfWickets.length - 1]
  const cell = 'px-1.5 text-right tabular-nums'

  return (
    <WatchTogether match={match} state={state} aside={aside}>
      <Card title={`${teamName(current.battingTeamId)} · ${current.runs}/${current.wickets} (${oversText(current.legalBalls)} ov)`}>
        {atCrease.length > 0 && (
          <table className="w-full text-sm">
            <thead className="text-left text-muted"><tr><th>Batter</th><th className={cell}>R</th><th className={cell}>B</th><th className={cell}>4s</th><th className={cell}>6s</th><th className={cell}>SR</th></tr></thead>
            <tbody>
              {atCrease.map((id) => {
                const b = current.batters?.[id] ?? { runs: 0, balls: 0, fours: 0, sixes: 0 }
                return (
                  <tr key={id} className="border-t border-line">
                    <td className="py-1.5">{name(id)}{id === current.strikerId && ' *'}</td>
                    <td className={`${cell} font-semibold`}>{b.runs}</td><td className={cell}>{b.balls}</td>
                    <td className={cell}>{b.fours}</td><td className={cell}>{b.sixes}</td><td className={cell}>{strikeRate(b.runs, b.balls)}</td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        )}
        {current.completed && <p className="text-sm text-soft">This innings is over. The full figures are on the <Link to="../scorecard" relative="path" className="text-accent-text underline">Scorecard</Link>.</p>}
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
    </WatchTogether>
  )
}
