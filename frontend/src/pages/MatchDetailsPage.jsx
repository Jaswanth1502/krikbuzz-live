import { useState } from 'react'
import { Link } from 'react-router-dom'
import { RefreshCw, VideoOff } from 'lucide-react'
import { Button, Card, Loading } from '../components/ui.jsx'
import { useMatch } from '../context/MatchContext.jsx'
import useAsync from '../hooks/useAsync.js'
import { adminApi, matchApi } from '../services/api.js'
import { errorMessage } from '../services/apiClient.js'
import { isAdmin, useAuthStore } from '../store/authStore.js'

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
      {status.message && <span className="text-gray-400" role="status">{status.message}</span>}
    </div>
  )
}

function Row({ label, children }) {
  return (
    <div className="flex justify-between gap-4 border-b border-charcoal-800 py-2 text-sm last:border-0">
      <span className="text-gray-400">{label}</span>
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

  return (
    <div className="grid gap-4 lg:grid-cols-3">
      <Card title="Match info" className="lg:col-span-2">
        <Row label="Fixture">{match.homeTeam.name} vs {match.awayTeam.name}</Row>
        <Row label="Data source">{match.source === 'SIMULATED' ? 'Krikbuzz simulator (demo match, not a real fixture)' : `CricketData (external id ${match.externalId})`}</Row>
        <Row label="Format">{match.format}{match.oversPerInnings ? `, ${match.oversPerInnings} overs per side` : ''}</Row>
        {match.tournament && <Row label="Tournament">{match.tournament.name}</Row>}
        {match.venue && <Row label="Venue">{match.venue}</Row>}
        {match.scheduledStart && <Row label="Start">{new Date(match.scheduledStart).toLocaleString()}</Row>}
        <Row label="Status">{match.status}</Row>
        {tossTeamId && <Row label="Toss">{teamName(tossTeamId)}, chose to {tossDecision?.toLowerCase()}</Row>}
        {match.resultText && <Row label="Result">{match.resultText}</Row>}
        {match.source === 'CRICKETDATA' && isAdmin(user) && <ProviderRefresh match={match} onDone={reloadMatch} />}
      </Card>
      <Card title="Video">
        {video.loading ? <Loading /> : (
          <div className="flex flex-col items-center gap-2 py-6 text-center text-sm text-gray-400">
            <VideoOff className="h-8 w-8" aria-hidden="true" />
            {video.data?.available ? 'Licensed video is available.' : (video.data?.message || video.error || 'Video is not available.')}
          </div>
        )}
      </Card>
      {[match.homeTeam, match.awayTeam].map((t) => (
        <Card key={t.id} title={`${t.name} squad`}>
          {squad(t.id).length ? (
            <ul className="grid grid-cols-2 gap-1 text-sm">
              {squad(t.id).map((p) => <li key={p.id}><Link to={`/players/${p.id}`} className="hover:text-emerald-300">{p.fullName}</Link> <span className="text-xs text-gray-500">{p.role?.replace('_', ' ').toLowerCase()}</span></li>)}
            </ul>
          ) : <p className="text-sm text-gray-400">No squad stored for this team.</p>}
        </Card>
      ))}
    </div>
  )
}
