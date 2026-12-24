import { Link } from 'react-router-dom'
import { SourcePill, StatusPill } from './MatchBadges.jsx'

export default function MatchCard({ match }) {
  return (
    <Link
      to={`/matches/${match.id}`}
      className="kb-card block bg-panel p-4 ring-1 ring-line transition hover:ring-accent/60"
    >
      <div className="flex items-center justify-between gap-2 text-xs text-muted">
        <span>{match.format}{match.oversPerInnings ? ` · ${match.oversPerInnings} ov` : ''}{match.tournament ? ` · ${match.tournament.name}` : ''}</span>
        <div className="flex gap-1"><SourcePill source={match.source} /><StatusPill status={match.status} /></div>
      </div>
      <div className="kb-display mt-3 space-y-0.5 text-lg">
        <div>{match.homeTeam.name}</div>
        <div>{match.awayTeam.name}</div>
      </div>
      <div className="mt-2 text-sm text-muted">{match.resultText || match.venue || (match.scheduledStart ? new Date(match.scheduledStart).toLocaleString() : '')}</div>
    </Link>
  )
}
