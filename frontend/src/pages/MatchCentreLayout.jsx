import { NavLink, Outlet, useParams } from 'react-router-dom'
import ScoreHeader from '../components/ScoreHeader.jsx'
import { ErrorState, Loading } from '../components/ui.jsx'
import { MatchContext } from '../context/MatchContext.jsx'
import useLiveMatch from '../hooks/useLiveMatch.js'

const TABS = [
  ['', 'Overview'], ['live', 'Live'], ['scorecard', 'Scorecard'], ['commentary', 'Commentary'],
  ['analytics', 'Analytics'], ['predictions', 'Predictions'], ['ask', 'Ask the Match'], ['chat', 'Fan chat'],
]

/** Match centre: one live connection shared by all tabs. */
export default function MatchCentreLayout() {
  const { matchId } = useParams()
  const live = useLiveMatch(Number(matchId))

  if (live.loading && !live.match) return <Loading label="Loading match…" />
  if (live.error && !live.match) return <ErrorState message={live.error} />

  return (
    <MatchContext.Provider value={live}>
      <div className="space-y-4">
        <ScoreHeader live={live} />
        <nav className="flex gap-1 overflow-x-auto border-b border-charcoal-700" aria-label="Match sections">
          {TABS.map(([path, label]) => (
            <NavLink key={path} to={path} end
              className={({ isActive }) => `whitespace-nowrap border-b-2 px-3 py-2 text-sm ${isActive ? 'border-emerald-400 text-emerald-300' : 'border-transparent text-gray-400 hover:text-white'}`}>
              {label}
            </NavLink>
          ))}
        </nav>
        <Outlet />
      </div>
    </MatchContext.Provider>
  )
}
