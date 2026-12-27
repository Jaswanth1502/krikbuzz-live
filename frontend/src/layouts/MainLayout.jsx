import { useEffect } from 'react'
import { NavLink, Outlet, Link, useLocation, useNavigationType } from 'react-router-dom'
import { LogIn, LogOut, Radio, Shield, Trophy, User, Users } from 'lucide-react'
import Logo from '../components/Logo.jsx'
import ThemeToggle from '../components/ThemeToggle.jsx'
import { isAdmin, useAuthStore } from '../store/authStore.js'
import { useThemeStore } from '../store/themeStore.js'
import useLogout from '../hooks/useLogout.js'
import usePageTitle from '../hooks/usePageTitle.js'

const linkClass = ({ isActive }) =>
  `px-1 py-4 text-sm font-semibold transition ${isActive ? 'text-ink shadow-[inset_0_-2px_0_var(--kb-accent)]' : 'text-muted hover:text-ink'}`

const tabClass = ({ isActive }) =>
  `flex flex-1 flex-col items-center gap-0.5 py-1 text-[11px] font-semibold ${isActive ? 'text-accent-text' : 'text-muted'}`

const TITLES = {
  '/': '', '/matches': 'Matches', '/leaderboard': 'Leaderboard', '/players': 'Players', '/profile': 'My profile',
  '/login': 'Log in', '/signup': 'Sign up', '/admin': 'Admin', '/admin/simulator': 'Demo simulator',
}

export default function MainLayout() {
  const { pathname, search, state } = useLocation()
  const navigation = useNavigationType()
  const matchId = /^\/matches\/([^/]+)/.exec(pathname)?.[1]
  usePageTitle(matchId ? undefined : TITLES[pathname] ?? (pathname.startsWith('/players/') ? 'Player' : ''))
  // a new page starts at the top; Back keeps the old position, and tabs of one match stay where they are
  const screen = matchId ? `match-${matchId}` : pathname
  useEffect(() => {
    if (navigation !== 'POP') window.scrollTo(0, 0)
  }, [screen]) // eslint-disable-line react-hooks/exhaustive-deps
  const from = pathname === '/login' || pathname === '/signup' ? state : { from: pathname + search }
  const user = useAuthStore((s) => s.user)
  const theme = useThemeStore((s) => s.theme)
  const logout = useLogout()

  useEffect(() => {
    document.documentElement.dataset.theme = theme
    document.querySelector('meta[name="theme-color"]')?.setAttribute('content', theme === 'day' ? '#fffcf5' : '#141417')
  }, [theme])

  return (
    <div className="flex min-h-screen flex-col">
      <header className="sticky top-0 z-20 border-b border-line bg-panel/95 backdrop-blur">
        <div className="mx-auto flex h-14 max-w-6xl items-center gap-6 px-4 md:h-16">
          <Link to="/" className="shrink-0"><Logo /></Link>
          <nav className="hidden flex-1 items-center gap-6 md:flex" aria-label="Main">
            <NavLink to="/matches" className={linkClass}>Matches</NavLink>
            <NavLink to="/leaderboard" className={linkClass}>Leaderboard</NavLink>
            <NavLink to="/players" className={linkClass}>Players</NavLink>
            {isAdmin(user) && <NavLink to="/admin" className={linkClass}><Shield className="mr-1 inline h-3.5 w-3.5" />Admin</NavLink>}
          </nav>
          <div className="ml-auto flex items-center gap-3">
            <span className="hidden md:block"><ThemeToggle /></span>
            <span className="md:hidden"><ThemeToggle compact /></span>
            {user ? (
              <div className="hidden items-center gap-2 md:flex">
                <NavLink to="/profile" className={linkClass}><User className="mr-1 inline h-3.5 w-3.5" />{user.displayName || user.username}</NavLink>
                <button type="button" onClick={logout} className="rounded-md p-1.5 text-muted hover:text-ink" aria-label="Log out">
                  <LogOut className="h-4 w-4" />
                </button>
              </div>
            ) : (
              <div className="hidden items-center gap-3 md:flex">
                <NavLink to="/login" state={from} className={linkClass}>Log in</NavLink>
                <Link to="/signup" state={from} className="kb-card bg-accent px-3 py-1.5 text-sm font-semibold text-on-accent hover:bg-accent-hover">Sign up</Link>
              </div>
            )}
          </div>
        </div>
      </header>
      <main className="mx-auto w-full max-w-6xl flex-1 px-4 py-5 pb-24 md:py-6 md:pb-6">
        <Outlet />
      </main>
      <footer className="hidden border-t border-line py-4 text-center text-xs text-faint md:block">
        Real match data from CricketData when configured · Simulated matches are labelled · Win-probability model trained on data from{' '}
        <a href="https://cricsheet.org" className="underline">Cricsheet</a>
      </footer>
      {/* Phones: the main sections sit in a thumb-reachable bar at the bottom. */}
      <nav className="fixed inset-x-0 bottom-0 z-20 flex border-t border-line bg-panel/95 px-2 pb-[max(0.5rem,env(safe-area-inset-bottom))] pt-1.5 backdrop-blur md:hidden" aria-label="Main">
        <NavLink to="/matches" className={tabClass}><Radio className="h-5 w-5" aria-hidden="true" />Matches</NavLink>
        <NavLink to="/leaderboard" className={tabClass}><Trophy className="h-5 w-5" aria-hidden="true" />Leaders</NavLink>
        <NavLink to="/players" className={tabClass}><Users className="h-5 w-5" aria-hidden="true" />Players</NavLink>
        {isAdmin(user) && <NavLink to="/admin" className={tabClass}><Shield className="h-5 w-5" aria-hidden="true" />Admin</NavLink>}
        {user
          ? <NavLink to="/profile" className={tabClass}><User className="h-5 w-5" aria-hidden="true" />Me</NavLink>
          : <NavLink to="/login" state={from} className={tabClass}><LogIn className="h-5 w-5" aria-hidden="true" />Log in</NavLink>}
      </nav>
    </div>
  )
}
