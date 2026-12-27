import { useEffect, useRef } from 'react'
import { Link, NavLink, Outlet, useLocation, useParams } from 'react-router-dom'
import ScoreHeader from '../components/ScoreHeader.jsx'
import { ErrorState, Loading } from '../components/ui.jsx'
import { MatchContext } from '../context/MatchContext.jsx'
import useLiveMatch from '../hooks/useLiveMatch.js'
import usePageTitle from '../hooks/usePageTitle.js'

const TABS = [
  ['', 'Overview'], ['live', 'Watch & chat'], ['scorecard', 'Scorecard'], ['commentary', 'Commentary'],
  ['analytics', 'Analytics'], ['predictions', 'Predictions'], ['ask', 'Ask the Match'], ['chat', 'Fan chat'],
]

const HEADER_PX = 72 // the sticky page header

/** Match centre: one live connection shared by all tabs. */
export default function MatchCentreLayout() {
  const { matchId } = useParams()
  const { pathname } = useLocation()
  const watching = /\/live\/?$/.test(pathname) // that tab shows its own compact score under the video
  const live = useLiveMatch(Number(matchId))

  const nav = useRef(null)
  const { homeTeam, awayTeam } = live.match ?? {}
  usePageTitle(homeTeam ? `${homeTeam.name} vs ${awayTeam.name}` : '')

  // Bring the open tab into view: sideways on a phone, and back up when a link further down opened it.
  useEffect(() => {
    const active = nav.current?.querySelector('[aria-current="page"]')
    if (!active) return
    nav.current.scrollLeft = active.offsetLeft - (nav.current.clientWidth - active.offsetWidth) / 2
    const top = nav.current.getBoundingClientRect().top - HEADER_PX
    if (top < 0) window.scrollBy(0, top)
  }, [pathname, homeTeam?.id])

  if (live.loading && !live.match) return <Loading label="Loading match…" />
  if (live.notFound) {
    return (
      <div className="py-20 text-center">
        <h1 className="kb-display text-2xl font-semibold">Match not found</h1>
        <Link to="/matches" className="mt-4 inline-block text-accent-text hover:underline">See all matches</Link>
      </div>
    )
  }
  if (live.error && !live.match) return <ErrorState message={live.error} onRetry={live.retry} />

  return (
    <MatchContext.Provider value={live}>
      <div className="space-y-4">
        {!watching && <ScoreHeader live={live} />}
        <nav ref={nav} className="kb-scroll-x relative -mx-4 flex gap-1 border-b border-line px-4 md:mx-0 md:px-0" aria-label="Match sections">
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
