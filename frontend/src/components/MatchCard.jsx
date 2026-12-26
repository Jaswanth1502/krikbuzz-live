import { Link } from 'react-router-dom'
import { Calendar, MapPin } from 'lucide-react'
import { SourcePill, StatusPill } from './MatchBadges.jsx'
import { countdownText, formatMatchDateTime, formatScoreLines, isResultAwaited, isScoreDelayed, isTestAtStumps, lastUpdatedIso, scoresForTeam } from '../utils/cricket.js'

function TeamLine({ match, team }) {
  const score = formatScoreLines(scoresForTeam(match, null, team))
  const isWinner = match.winnerTeamId && match.winnerTeamId === team.id
  return (
    <div className="flex items-center justify-between gap-3">
      <div className="flex min-w-0 items-center gap-2">
        {team.logoUrl ? (
          <img src={team.logoUrl} alt="" className="h-5 w-5 shrink-0 rounded-full object-contain bg-raised" loading="lazy" />
        ) : (
          <span className="inline-flex h-5 w-5 shrink-0 items-center justify-center rounded-full bg-raised text-[10px] font-bold text-muted">
            {(team.shortName || team.name || '?').slice(0, 2)}
          </span>
        )}
        <span className={`truncate font-semibold ${isWinner ? 'text-accent-text' : ''}`}>{team.name}</span>
      </div>
      {score ? (
        <span className={`shrink-0 tabular-nums text-sm ${isWinner ? 'font-bold text-ink' : 'font-semibold text-soft'}`}>
          {score.primary}
          {score.overs && <span className="ml-1 text-xs font-normal text-muted">({score.overs})</span>}
        </span>
      ) : (
        <span className="shrink-0 text-xs text-faint">–</span>
      )}
    </div>
  )
}

export default function MatchCard({ match }) {
  const statusLine = match.resultText || match.statusText
  const isUpcoming = match.status === 'SCHEDULED'
  const countdown = isUpcoming ? countdownText(match.scheduledStart) : ''
  const resultAwaited = isResultAwaited(match)
  const stumps = isTestAtStumps(match)
  const delayed = isScoreDelayed(match, null)
  const updatedIso = lastUpdatedIso(match, null)

  return (
    <Link
      to={`/matches/${match.id}`}
      className="kb-card flex flex-col justify-between bg-panel p-4 ring-1 ring-line transition hover:ring-accent/60"
    >
      <div>
        <div className="flex items-center justify-between gap-2 text-xs text-muted">
          <span className="truncate">
            {match.format}{match.oversPerInnings ? ` · ${match.oversPerInnings} ov` : ''}
            {match.tournament ? ` · ${match.tournament.name}` : ''}
          </span>
          <div className="flex shrink-0 gap-1 whitespace-nowrap"><SourcePill source={match.source} /><StatusPill status={match.status} delayed={delayed} resultAwaited={resultAwaited} stumps={stumps} /></div>
        </div>

        <div className="mt-3 space-y-2">
          <TeamLine match={match} team={match.homeTeam} />
          <TeamLine match={match} team={match.awayTeam} />
        </div>
      </div>

      <div className="mt-3 space-y-1 border-t border-line pt-2.5 text-xs">
        {statusLine ? (
          <div className={`font-medium ${match.status === 'LIVE' ? 'text-live' : match.status === 'COMPLETED' ? 'text-accent-text' : 'text-soft'}`}>
            {statusLine}
          </div>
        ) : isUpcoming && countdown ? (
          <div className="font-medium text-info">{countdown}</div>
        ) : null}
        {match.scheduledStart && (
          <div className="flex items-center gap-1.5 text-muted">
            <Calendar className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
            <span className="truncate">{formatMatchDateTime(match.scheduledStart)}{isUpcoming && statusLine && countdown ? ` · ${countdown}` : ''}</span>
          </div>
        )}
        {match.venue && (
          <div className="flex items-center gap-1.5 text-muted">
            <MapPin className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
            <span className="truncate">{match.venue}</span>
          </div>
        )}
        {match.status === 'LIVE' && updatedIso && (
          <div className="text-muted">Last updated {new Date(updatedIso).toLocaleTimeString()}</div>
        )}
      </div>
    </Link>
  )
}
