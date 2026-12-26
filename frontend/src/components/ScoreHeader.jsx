import { Calendar, MapPin } from 'lucide-react'
import BallChip from './BallChip.jsx'
import { SourcePill, StatusPill } from './MatchBadges.jsx'
import { countdownText, formatGmtTime, formatMatchDateTime, formatScoreLines, isResultAwaited, isScoreDelayed, isTestAtStumps, lastUpdatedIso, runRate, scoresForTeam } from '../utils/cricket.js'

/** The premium scoreboard strip shown on every match page. */
export default function ScoreHeader({ live }) {
  const { match, state, teamName, name } = live
  if (!match) return null
  const innings = state?.innings ?? []
  const current = innings[innings.length - 1]
  const snapshot = state?.snapshot
  const tossTeamId = state?.tossWinnerTeamId ?? match.tossWinnerTeamId
  const tossDecision = state?.tossWinnerTeamId ? state.tossDecision : match.tossDecision
  const resultText = match.resultText || state?.result?.text || snapshot?.statusText || match.statusText
  const isUpcoming = match.status === 'SCHEDULED'
  const countdown = isUpcoming ? countdownText(match.scheduledStart) : ''
  const resultAwaited = isResultAwaited(match)
  const stumps = isTestAtStumps(match)
  const delayed = isScoreDelayed(match, state)
  const updatedIso = lastUpdatedIso(match, state)

  const teamRow = (team) => {
    const score = formatScoreLines(scoresForTeam(match, state, team))
    const isWinner = match.winnerTeamId && match.winnerTeamId === team.id
    return (
      <div className="flex items-center justify-between gap-4">
        <div className="flex min-w-0 items-center gap-2.5">
          {team.logoUrl ? (
            <img src={team.logoUrl} alt="" className="h-7 w-7 shrink-0 rounded-full object-contain bg-raised" />
          ) : (
            <span className="inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-raised text-xs font-bold text-muted">
              {(team.shortName || team.name || '?').slice(0, 3)}
            </span>
          )}
          <span className={`kb-display truncate text-xl md:text-2xl ${isWinner ? 'text-accent-text' : ''}`}>{team.name}</span>
        </div>
        <span className="kb-display shrink-0 text-2xl tabular-nums md:text-4xl">
          {score ? (
            <>
              {score.primary}
              {score.overs && (
                <span className="ml-2 font-sans text-sm font-medium normal-case not-italic tracking-normal text-muted">
                  ({score.overs})
                </span>
              )}
            </>
          ) : '–'}
        </span>
      </div>
    )
  }

  return (
    <div className="kb-card bg-panel p-4 ring-1 ring-line md:p-5">
      <div className="mb-3 flex flex-wrap items-center gap-2 text-xs text-muted">
        <StatusPill status={match.status} delayed={delayed} resultAwaited={resultAwaited} stumps={stumps} />
        <SourcePill source={match.source} />
        <span>{match.format}{match.oversPerInnings ? ` · ${match.oversPerInnings} overs` : ''}</span>
        {match.tournament && <span className="font-medium text-soft">· {match.tournament.name}</span>}
      </div>
      <div className="space-y-2.5">
        {teamRow(match.homeTeam)}
        {teamRow(match.awayTeam)}
      </div>
      {current && !current.completed && state.phase !== 'COMPLETED' && (
        <div className="mt-4 grid gap-3 border-t border-line pt-4 text-sm sm:grid-cols-3">
          <div>
            <div className="text-muted">Batting</div>
            <div>{name(current.strikerId)}* · {current.batters?.[current.strikerId]?.runs ?? 0} ({current.batters?.[current.strikerId]?.balls ?? 0})</div>
            <div className="text-soft">{name(current.nonStrikerId)} · {current.batters?.[current.nonStrikerId]?.runs ?? 0} ({current.batters?.[current.nonStrikerId]?.balls ?? 0})</div>
          </div>
          <div>
            <div className="text-muted">Bowling</div>
            <div>{name(current.currentBowlerId)}</div>
            <div className="text-soft">CRR {runRate(current.runs, current.legalBalls)}
              {current.target && ` · need ${Math.max(0, current.target - current.runs)} from ${Math.max(0, state.oversPerInnings * 6 - current.legalBalls)}`}
            </div>
          </div>
          <div>
            <div className="text-muted">This over</div>
            <div className="mt-1 flex flex-wrap gap-1">
              {(current.currentOver ?? []).map((b, i) => <BallChip key={i} label={b} />)}
              {current.freeHitNext && <span className="text-xs text-warn">Free hit next</span>}
            </div>
          </div>
        </div>
      )}
      {resultText && (
        <p className={`mt-3 font-semibold ${match.status === 'LIVE' ? 'text-live' : 'text-accent-text'}`}>
          {resultText}
          {isUpcoming && countdown ? <span className="ml-2 font-normal text-info">({countdown})</span> : null}
        </p>
      )}
      {!resultText && isUpcoming && countdown && (
        <p className="mt-3 font-semibold text-info">{countdown}</p>
      )}
      <div className="mt-3 flex flex-wrap items-center gap-x-4 gap-y-1 border-t border-line pt-3 text-xs text-muted">
        {match.scheduledStart && (
          <span className="inline-flex items-center gap-1.5">
            <Calendar className="h-3.5 w-3.5" aria-hidden="true" />
            {formatMatchDateTime(match.scheduledStart)} ({formatGmtTime(match.scheduledStart)})
          </span>
        )}
        {match.venue && (
          <span className="inline-flex items-center gap-1.5">
            <MapPin className="h-3.5 w-3.5" aria-hidden="true" />
            {match.venue}
          </span>
        )}
        {updatedIso && (
          <span>Last updated {new Date(updatedIso).toLocaleTimeString()}</span>
        )}
      </div>
      {tossTeamId && (
        <p className="mt-2 text-xs text-muted">{teamName(tossTeamId)} won the toss and chose to {tossDecision?.toLowerCase()}.</p>
      )}
    </div>
  )
}
