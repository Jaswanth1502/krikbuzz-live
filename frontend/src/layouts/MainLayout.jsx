import { NavLink, Outlet, Link, useNavigate } from 'react-router-dom'
import { LogOut, Radio, Shield, User } from 'lucide-react'
import { isAdmin, useAuthStore } from '../store/authStore.js'
import { authApi } from '../services/api.js'
import { resetConnection } from '../services/liveSocket.js'

const linkClass = ({ isActive }) =>
  `rounded-md px-3 py-1.5 text-sm ${isActive ? 'bg-pitch-800 text-emerald-300' : 'text-gray-300 hover:text-white'}`

export default function MainLayout() {
  const { user, refreshToken, clear } = useAuthStore()
  const navigate = useNavigate()

  const logout = async () => {
    try {
      if (refreshToken) await authApi.logout(refreshToken)
    } catch {
      // the session is cleared locally either way
    }
    clear()
    resetConnection()
    navigate('/')
  }

  return (
    <div className="flex min-h-screen flex-col">
      <header className="sticky top-0 z-10 border-b border-charcoal-700 bg-charcoal-900/95 backdrop-blur">
        <div className="mx-auto flex h-14 max-w-6xl items-center gap-4 px-4">
          <Link to="/" className="flex items-center gap-2 font-semibold tracking-tight">
            <Radio className="h-5 w-5 text-emerald-400" aria-hidden="true" />
            Krikbuzz <span className="text-emerald-400">Live</span>
          </Link>
          <nav className="flex flex-1 items-center gap-1 overflow-x-auto" aria-label="Main">
            <NavLink to="/matches" className={linkClass}>Matches</NavLink>
            <NavLink to="/leaderboard" className={linkClass}>Leaderboard</NavLink>
            <NavLink to="/players" className={linkClass}>Players</NavLink>
            {isAdmin(user) && <NavLink to="/admin" className={linkClass}><Shield className="mr-1 inline h-3.5 w-3.5" />Admin</NavLink>}
          </nav>
          {user ? (
            <div className="flex items-center gap-2">
              <NavLink to="/profile" className={linkClass}><User className="mr-1 inline h-3.5 w-3.5" />{user.displayName || user.username}</NavLink>
              <button type="button" onClick={logout} className="rounded-md p-1.5 text-gray-400 hover:text-white" aria-label="Log out">
                <LogOut className="h-4 w-4" />
              </button>
            </div>
          ) : (
            <div className="flex items-center gap-2">
              <NavLink to="/login" className={linkClass}>Log in</NavLink>
              <Link to="/signup" className="rounded-md bg-emerald-500 px-3 py-1.5 text-sm font-semibold text-pitch-950 hover:bg-emerald-400">Sign up</Link>
            </div>
          )}
        </div>
      </header>
      <main className="mx-auto w-full max-w-6xl flex-1 px-4 py-6">
        <Outlet />
      </main>
      <footer className="border-t border-charcoal-700 py-4 text-center text-xs text-gray-500">
        Real match data from CricketData when configured · Simulated matches are labelled · Win-probability model trained on data from{' '}
        <a href="https://cricsheet.org" className="underline">Cricsheet</a>
      </footer>
    </div>
  )
}
