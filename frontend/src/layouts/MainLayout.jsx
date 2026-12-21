import { Outlet, Link } from 'react-router-dom'
import { Radio } from 'lucide-react'

export default function MainLayout() {
  return (
    <div className="min-h-screen flex flex-col">
      <header className="border-b border-charcoal-700 bg-charcoal-900">
        <div className="mx-auto max-w-6xl px-4 h-14 flex items-center gap-2">
          <Radio className="h-5 w-5 text-emerald-400" aria-hidden="true" />
          <Link to="/" className="font-semibold tracking-tight">
            Krikbuzz <span className="text-emerald-400">Live</span>
          </Link>
        </div>
      </header>
      <main className="flex-1 mx-auto w-full max-w-6xl px-4 py-8">
        <Outlet />
      </main>
    </div>
  )
}
