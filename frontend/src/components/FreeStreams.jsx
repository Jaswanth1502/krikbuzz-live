import { Link } from 'react-router-dom'
import { MessageCircle, Play } from 'lucide-react'
import { StatusPill } from './MatchBadges.jsx'
import { Card } from './ui.jsx'
import useAsync from '../hooks/useAsync.js'
import useVisibleInterval from '../hooks/useVisibleInterval.js'
import { matchApi } from '../services/api.js'
import { formatScoreLines, scoresForTeam } from '../utils/cricket.js'

/** Matches whose official free stream plays inside the app. Hidden when there are none. */
export default function FreeStreams() {
  const streams = useAsync(() => matchApi.streams(), [])
  useVisibleInterval(() => streams.refresh(), 60_000)
  if (!streams.data?.length) return null
  return (
    <Card title="Free live streams" action={<span className="text-xs text-muted">Official streams that play here</span>}>
      <div className="grid grid-cols-1 gap-4 md:grid-cols-2 lg:grid-cols-3">
        {streams.data.map(({ match, attribution, thumbnailUrl }) => (
          <Link key={match.id} to={`/matches/${match.id}/live`} className="kb-card group overflow-hidden bg-panel ring-1 ring-line transition hover:ring-accent/60">
            <div className="relative aspect-video bg-black">
              {thumbnailUrl && <img src={thumbnailUrl} alt="" className="h-full w-full object-cover" loading="lazy" />}
              <span className="absolute inset-0 grid place-items-center">
                <span className="grid h-12 w-12 place-items-center rounded-full bg-black/70 text-white"><Play className="ml-0.5 h-6 w-6 fill-current" aria-hidden="true" /></span>
              </span>
              <span className="absolute left-2 top-2"><StatusPill status={match.status} /></span>
            </div>
            <div className="space-y-1.5 p-3 text-sm">
              {[match.homeTeam, match.awayTeam].map((t) => {
                const score = formatScoreLines(scoresForTeam(match, null, t))
                return (
                  <div key={t.id} className="flex justify-between gap-3">
                    <span className="truncate font-semibold">{t.name}</span>
                    <span className="shrink-0 font-semibold tabular-nums text-soft">{score?.primary ?? '–'}{score?.overs && <span className="ml-1 text-xs font-normal text-muted">({score.overs})</span>}</span>
                  </div>
                )
              })}
              <div className="flex items-center justify-between gap-3 border-t border-line pt-2 text-xs">
                <span className="truncate text-muted">{attribution}</span>
                <span className="inline-flex shrink-0 items-center gap-1 font-semibold text-accent-text"><MessageCircle className="h-3.5 w-3.5" aria-hidden="true" />Watch & chat</span>
              </div>
            </div>
          </Link>
        ))}
      </div>
    </Card>
  )
}
