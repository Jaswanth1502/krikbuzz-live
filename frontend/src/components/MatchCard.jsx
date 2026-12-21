import { Link } from 'react-router-dom'
import { SourcePill, StatusPill } from './MatchBadges.jsx'

export default function MatchCard({ match }) {
  return (
    <Link
      to={`/matches/${match.id}`}
      className="block rounded-xl bg-charcoal-900 p-4 ring-1 ring-charcoal-700 transition hover:ring-emerald-500/60"
    >
      <div className="flex items-center justify-between gap-2 text-xs text-gray-400">
        <span>{match.format}{match.oversPerInnings ? ` · ${match.oversPerInnings} ov` : ''}{match.tournament ? ` · ${match.tournament.name}` : ''}</span>
        <div className="flex gap-1"><SourcePill source={match.source} /><StatusPill status={match.status} /></div>
      </div>
      <div className="mt-3 space-y-1 font-semibold">
        <div>{match.homeTeam.name}</div>
        <div>{match.awayTeam.name}</div>
      </div>
      <div className="mt-2 text-sm text-gray-400">{match.resultText || match.venue || (match.scheduledStart ? new Date(match.scheduledStart).toLocaleString() : '')}</div>
    </Link>
  )
}
