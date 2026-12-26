import { NavLink, Outlet, useLocation, useParams } from 'react-router-dom'
import ScoreHeader from '../components/ScoreHeader.jsx'
import { ErrorState, Loading } from '../components/ui.jsx'
import { MatchContext } from '../context/MatchContext.jsx'
import useLiveMatch from '../hooks/useLiveMatch.js'

const TABS = [
  ['', 'Overview'], ['live', 'Watch & chat'], ['scorecard', 'Scorecard'], ['commentary', 'Commentary'],
  ['analytics', 'Analytics'], ['predictions', 'Predictions'], ['ask', 'Ask the Match'], ['chat', 'Fan chat'],
]

/** Match centre: one live connection shared by all tabs. */
export default function MatchCentreLayout() {
  const { matchId } = useParams()
  const watching = /\/live\/?$/.test(useLocation().pathname) // that tab shows its own compact score under the video
  const live = useLiveMatch(Number(matchId))

  if (live.loading && !live.match) return <Loading label="Loading match…" />
  if (live.error && !live.match) return <ErrorState message={live.error} />

  return (
    <MatchContext.Provider value={live}>
      <div className="space-y-4">
        {!watching && <ScoreHeader live={live} />}
        <nav className="kb-scroll-x -mx-4 flex gap-1 border-b border-line px-4 md:mx-0 md:px-0" aria-label="Match sections">
          {TABS.map(([path, label]) => (
            <NavLink key={path} to={path} end
              className={({ isActive }) => `whitespace-nowrap border-b-2 px-3 py-2.5 text-sm font-semibold ${isActive ? 'border-accent text-ink' : 'border-transparent text-muted hover:text-ink'}`}>
              {label}
            </NavLink>
          ))}
        </nav>
        <Outlet />
      </div>
    </MatchContext.Provider>
  )
}
