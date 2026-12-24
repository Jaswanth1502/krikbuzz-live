import { useChartColors } from '../utils/chartColors.js'

/** Two-colour bar of the home/away win chance, with the model version for transparency. */
export default function WinProbabilityBar({ data, match }) {
  const colors = useChartColors()
  if (!data) return null
  if (!data.available) return <p className="text-sm text-muted">{data.note}</p>
  const home = Math.round(data.latest.homeWinProbability * 100)
  return (
    <div className="space-y-2">
      <div className="flex justify-between text-sm font-semibold">
        <span>{match.homeTeam.shortName} {home}%</span>
        <span>{100 - home}% {match.awayTeam.shortName}</span>
      </div>
      <div className="flex h-3 overflow-hidden rounded-full bg-raised-2" role="img" aria-label={`${match.homeTeam.name} ${home}% to win`}>
        <div className="transition-all" style={{ width: `${home}%`, background: colors.home }} />
        <div className="ml-0.5 flex-1" style={{ background: colors.away }} />
      </div>
      <p className="text-xs text-faint">Model {data.modelVersion}{data.evaluated ? ' · evaluated on held-out matches' : ''} · score state only, no team strength</p>
    </div>
  )
}
