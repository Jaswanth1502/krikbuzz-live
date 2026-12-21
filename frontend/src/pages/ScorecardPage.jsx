import { Link } from 'react-router-dom'
import { Card, EmptyState } from '../components/ui.jsx'
import { useMatch } from '../context/MatchContext.jsx'
import { economy, oversText, strikeRate, titleCase } from '../utils/cricket.js'

function dismissalText(b, name) {
  if (!b.out) return 'not out'
  const how = titleCase(b.dismissal)
  return b.dismissedBy ? `${how} (b ${name(b.dismissedBy)})` : how
}

export default function ScorecardPage() {
  const { state, name, teamName, match } = useMatch()
  if (!state?.innings?.length) {
    return (
      <EmptyState>
        {state?.snapshot ? `Only the provider's score summary is available for this match: ${state.snapshot.lines.map((l) => `${l.inning} ${l.runs}/${l.wickets} (${l.overs})`).join(' · ')}` : 'No scorecard yet.'}
      </EmptyState>
    )
  }
  return (
    <div className="space-y-4">
      {state.innings.map((inn) => (
        <Card key={inn.number} title={`${teamName(inn.battingTeamId)} · ${inn.runs}/${inn.wickets} (${oversText(inn.legalBalls)} ov)${inn.completed ? '' : ' · in progress'}`}>
          <div className="overflow-x-auto">
            <table className="w-full min-w-[520px] text-sm">
              <thead className="text-left text-gray-400">
                <tr><th className="py-1">Batter</th><th></th><th className="text-right">R</th><th className="text-right">B</th><th className="text-right">4s</th><th className="text-right">6s</th><th className="text-right">SR</th></tr>
              </thead>
              <tbody>
                {inn.battingOrder.map((id) => {
                  const b = inn.batters[id]
                  return (
                    <tr key={id} className="border-t border-charcoal-800">
                      <td className="py-1.5"><Link to={`/players/${id}`} className="hover:text-emerald-300">{name(id)}</Link>{id === inn.strikerId && !inn.completed ? ' *' : ''}</td>
                      <td className="text-xs text-gray-400">{dismissalText(b, name)}</td>
                      <td className="text-right font-semibold">{b.runs}</td><td className="text-right">{b.balls}</td>
                      <td className="text-right">{b.fours}</td><td className="text-right">{b.sixes}</td><td className="text-right">{strikeRate(b.runs, b.balls)}</td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
          <p className="mt-2 text-sm text-gray-300">
            Extras {inn.extras.wides + inn.extras.noBalls + inn.extras.byes + inn.extras.legByes + inn.extras.penalty}
            {' '}(wd {inn.extras.wides}, nb {inn.extras.noBalls}, b {inn.extras.byes}, lb {inn.extras.legByes})
            {inn.target && <> · Target {inn.target}</>}
          </p>
          {inn.fallOfWickets.length > 0 && (
            <p className="mt-1 text-xs text-gray-400">
              Fall of wickets: {inn.fallOfWickets.map((f) => `${f.runs}-${f.wicket} (${name(f.batterId)}, ${f.overs})`).join(', ')}
            </p>
          )}
          <div className="mt-4 overflow-x-auto">
            <table className="w-full min-w-[520px] text-sm">
              <thead className="text-left text-gray-400">
                <tr><th className="py-1">Bowler</th><th className="text-right">O</th><th className="text-right">M</th><th className="text-right">R</th><th className="text-right">W</th><th className="text-right">Econ</th><th className="text-right">Dots</th><th className="text-right">Wd/Nb</th></tr>
              </thead>
              <tbody>
                {inn.bowlingOrder.map((id) => {
                  const b = inn.bowlers[id]
                  return (
                    <tr key={id} className="border-t border-charcoal-800">
                      <td className="py-1.5"><Link to={`/players/${id}`} className="hover:text-emerald-300">{name(id)}</Link></td>
                      <td className="text-right">{oversText(b.legalBalls)}</td><td className="text-right">{b.maidens}</td>
                      <td className="text-right">{b.runsConceded}</td><td className="text-right font-semibold">{b.wickets}</td>
                      <td className="text-right">{economy(b.runsConceded, b.legalBalls)}</td><td className="text-right">{b.dots}</td><td className="text-right">{b.wides}/{b.noBalls}</td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        </Card>
      ))}
      {match.resultText && <p className="font-semibold text-emerald-300">{match.resultText}</p>}
    </div>
  )
}
