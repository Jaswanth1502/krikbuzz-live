import { useState } from 'react'
import { Link } from 'react-router-dom'
import { PlayCircle, RefreshCw, VideoOff } from 'lucide-react'
import { Button, Card, Loading } from '../components/ui.jsx'
import { useMatch } from '../context/MatchContext.jsx'
import useAsync from '../hooks/useAsync.js'
import { adminApi, matchApi } from '../services/api.js'
import { errorMessage } from '../services/apiClient.js'
import { isAdmin, useAuthStore } from '../store/authStore.js'
import { countdownText, formatGmtTime, formatMatchDateTime, statusLabel, statusLine } from '../utils/cricket.js'

/** Admin-only: re-import this real match from CricketData match_info (adds toss and winner). Uses one API call. */
function ProviderRefresh({ match, onDone }) {
  const [status, setStatus] = useState({ busy: false, message: null })
  const refresh = async () => {
    setStatus({ busy: true, message: null })
    try {
      await adminApi.syncCricketDataMatch(match.externalId)
      await onDone()
      setStatus({ busy: false, message: 'Updated from CricketData.' })
    } catch (e) {
      setStatus({ busy: false, message: errorMessage(e) })
    }
  }
  return (
    <div className="mt-3 flex items-center gap-3 text-sm">
      <Button variant="ghost" onClick={refresh} disabled={status.busy}>
        <RefreshCw className="h-4 w-4" aria-hidden="true" />{status.busy ? 'Refreshing…' : 'Refresh from CricketData'}
      </Button>
      {status.message && <span className="text-muted" role="status">{status.message}</span>}
    </div>
  )
}

function Row({ label, children }) {
  return (
    <div className="flex justify-between gap-4 border-b border-line py-2 text-sm last:border-0">
      <span className="text-muted">{label}</span>
      <span className="text-right">{children}</span>
    </div>
  )
}

export default function MatchDetailsPage() {
  const { match, state, teamName, players, reloadMatch } = useMatch()
  const user = useAuthStore((s) => s.user)
  // simulated matches keep the toss in the event state; real ones on the match itself (from match_info)
  const tossTeamId = state?.tossWinnerTeamId ?? match.tossWinnerTeamId
  const tossDecision = state?.tossWinnerTeamId ? state.tossDecision : match.tossDecision
  const video = useAsync(() => matchApi.video(match.id), [match.id])
  const squad = (teamId) => Object.values(players).filter((p) => p.teamId === teamId)
  const isUpcoming = match.status === 'SCHEDULED'
  const progress = match.status === 'COMPLETED' ? '' : statusLine(match, state)
  const teams = [match.homeTeam, match.awayTeam].filter((t) => squad(t.id).length) // the feed has no squads for real matches

  return (
    <div className="grid gap-4 lg:grid-cols-3">
      <Card title="Match info" className="lg:col-span-2">
        <Row label="Fixture">{match.homeTeam.name} vs {match.awayTeam.name}</Row>
        {match.tournament && <Row label="Series / Tournament">{match.tournament.name}</Row>}
        <Row label="Format">{match.format}{match.oversPerInnings ? `, ${match.oversPerInnings} overs per side` : ''}</Row>
        <Row label="Status">{statusLabel(match.status)}{progress ? ` · ${progress}` : ''}</Row>
        {match.scheduledStart && (
          <Row label="Date & Time">
            <span>
              {formatMatchDateTime(match.scheduledStart)}
              <span className="ml-2 text-xs text-muted">({formatGmtTime(match.scheduledStart)})</span>
              {isUpcoming && countdownText(match.scheduledStart) && (
                <span className="ml-2 text-xs font-semibold text-info">· {countdownText(match.scheduledStart)}</span>
              )}
            </span>
          </Row>
        )}
        {match.venue && <Row label="Venue">{match.venue}</Row>}
        {tossTeamId && <Row label="Toss">{teamName(tossTeamId)}, chose to {tossDecision?.toLowerCase()}</Row>}
        {match.resultText && <Row label="Result"><span className="font-semibold text-accent-text">{match.resultText}</span></Row>}
        <Row label="Data source">{match.source === 'SIMULATED' ? 'Krikbuzz simulator (demo match, not a real fixture)' : `CricketData (id ${match.externalId})`}</Row>
        {match.source === 'CRICKETDATA' && isAdmin(user) && <ProviderRefresh match={match} onDone={reloadMatch} />}
      </Card>
      <Card title="Video">
        {video.loading ? <Loading /> : video.data?.available ? (
          <div className="flex flex-col items-center gap-2 py-6 text-center text-sm">
            <PlayCircle className="h-8 w-8 text-accent-text" aria-hidden="true" />
            <span>Live video from {video.data.stream.attribution}.</span>
            <Link to="live" className="font-semibold text-accent-text">Watch and chat with fans</Link>
          </div>
        ) : video.data?.officialLink && match.status !== 'COMPLETED' && match.status !== 'ABANDONED' ? (
          <div className="flex flex-col items-center gap-2 py-6 text-center text-sm">
            <PlayCircle className="h-8 w-8 text-accent-text" aria-hidden="true" />
            <span>This match is on {video.data.officialLink.name}.</span>
            <Link to="live" className="font-semibold text-accent-text">Watch and chat with fans</Link>
          </div>
        ) : (
          <div className="flex flex-col items-center gap-2 py-6 text-center text-sm text-muted">
            <VideoOff className="h-8 w-8" aria-hidden="true" />
            {video.data?.message || video.error || 'No live video for this match.'}
          </div>
        )}
      </Card>
      {teams.map((t) => (
        <Card key={t.id} title={`${t.name} squad`}>
            <ul className="grid grid-cols-2 gap-1 text-sm">
              {squad(t.id).map((p) => <li key={p.id}><Link to={`/players/${p.id}`} className="hover:text-accent-text">{p.fullName}</Link> <span className="text-xs text-faint">{p.role?.replace(/_/g, ' ').toLowerCase()}</span></li>)}
            </ul>
        </Card>
      ))}
    </div>
  )
}
