import { useEffect, useState } from 'react'
import { Button, EmptyState, Loading } from '../components/ui.jsx'
import ScorecardView from '../components/ScorecardView.jsx'
import { useMatch } from '../context/MatchContext.jsx'
import { adminApi, matchApi } from '../services/api.js'
import { errorMessage } from '../services/apiClient.js'
import { useAuthStore, isAdmin } from '../store/authStore.js'
import { economy, oversText, runRate, snapshotRunRate, strikeRate, titleCase } from '../utils/cricket.js'
import { scorecardInnings } from '../utils/snapshots.js'

/** Short form used on scorecards. The demo feed records the bowler, not the fielder. */
function dismissalText(b, name) {
  if (!b.out) return 'not out'
  const bowler = b.dismissedBy ? ` b ${name(b.dismissedBy)}` : ''
  switch (b.dismissal) {
    case 'BOWLED': return bowler.trim() || 'bowled'
    case 'CAUGHT': return `caught${bowler}`
    case 'LBW': return `lbw${bowler}`
    case 'STUMPED': return `stumped${bowler}`
    default: return titleCase(b.dismissal).toLowerCase()
  }
}

/** Players of the batting side who have no innings yet, only when the squad is exactly an eleven. */
function notBatted(inn, players) {
  const squad = Object.values(players ?? {}).filter((p) => p.teamId === inn.battingTeamId)
  if (squad.length !== 11) return []
  return squad.filter((p) => !inn.battingOrder.includes(p.id)).map((p) => p.fullName)
}

function simulatedInnings(state, players, name, teamName) {
  return state.innings.map((inn) => {
    const x = inn.extras
    const inProgress = !inn.completed
    const atCrease = (id) => inProgress && (id === inn.strikerId || id === inn.nonStrikerId)
    return {
      key: inn.number, title: teamName(inn.battingTeamId), runs: inn.runs, wickets: inn.wickets,
      overs: oversText(inn.legalBalls), runRate: runRate(inn.runs, inn.legalBalls), target: inn.target, inProgress,
      extras: x.wides + x.noBalls + x.byes + x.legByes + x.penalty,
      extrasDetail: `b ${x.byes}, lb ${x.legByes}, wd ${x.wides}, nb ${x.noBalls}${x.penalty ? `, p ${x.penalty}` : ''}`,
      toBat: notBatted(inn, players),
      batting: inn.battingOrder.map((id) => {
        const b = inn.batters[id]
        return { name: name(id), href: `/players/${id}`, batting: atCrease(id), dismissal: atCrease(id) ? 'batting' : dismissalText(b, name),
          runs: b.runs, balls: b.balls, fours: b.fours, sixes: b.sixes, strikeRate: strikeRate(b.runs, b.balls) }
      }),
      bowling: inn.bowlingOrder.map((id) => {
        const b = inn.bowlers[id]
        return { name: name(id), href: `/players/${id}`, overs: oversText(b.legalBalls), maidens: b.maidens, runs: b.runsConceded,
          wickets: b.wickets, wides: b.wides, noBalls: b.noBalls, economy: economy(b.runsConceded, b.legalBalls) }
      }),
      fallOfWickets: inn.fallOfWickets.map((f) => ({ ...f, name: name(f.batterId) })),
    }
  })
}

/** Innings of a real match: `lines` is the saved scorecard, or only the latest scores. */
function providerInnings(match, lines, events) {
  return scorecardInnings(match, lines, events).map((inn, i) => {
    const bowling = inn.bowling ?? []
    const wides = bowling.reduce((n, b) => n + b.wides, 0)
    const noBalls = bowling.reduce((n, b) => n + b.noBalls, 0)
    return {
      key: `${inn.title}-${i}`, title: inn.title, runs: inn.runs, wickets: inn.wickets ?? 0, overs: inn.overs,
      runRate: snapshotRunRate(inn.runs, inn.overs), target: inn.target,
      extras: inn.batting ? inn.extras : null,
      extrasDetail: bowling.length > 0 && wides + noBalls <= inn.extras ? `wd ${wides}, nb ${noBalls}` : null,
      batting: (inn.batting ?? []).map((b) => ({ ...b, dismissal: b.dismissal || (b.notOut ? 'not out' : ''), strikeRate: strikeRate(b.runs, b.balls) })),
      bowling: bowling.map((b) => ({ ...b, economy: Number(b.economy).toFixed(2) })),
    }
  })
}

function ProviderScorecard({ match, state, events }) {
  const user = useAuthStore((s) => s.user)
  const admin = isAdmin(user)
  const [sc, setSc] = useState({ loading: true, data: null })
  const [syncing, setSyncing] = useState(false)
  const [syncError, setSyncError] = useState(null)
  const [allowance, setAllowance] = useState(null)

  useEffect(() => {
    let cancelled = false
    const load = () => {
      matchApi.scorecard(match.id)
        .then((data) => { if (!cancelled) setSc({ loading: false, data }) })
        .catch(() => { if (!cancelled) setSc({ loading: false, data: null }) })
    }
    load()
    if (match.status === 'LIVE') {
      const id = setInterval(() => {
        if (typeof document !== 'undefined' && document.visibilityState !== 'visible') return
        load()
      }, 60000)
      return () => { cancelled = true; clearInterval(id) }
    }
    return () => { cancelled = true }
  }, [match.id, match.status])

  const canRefresh = admin && Boolean(match.externalId) && match.status !== 'SCHEDULED'
  const isFinal = Boolean(sc.data?.available && sc.data.finalCard)

  // Read again after every refresh, because each one uses some of the day's CricketData requests.
  useEffect(() => {
    if (!canRefresh || isFinal || syncing) return undefined
    let cancelled = false
    adminApi.cricketData()
      .then((data) => { if (!cancelled) setAllowance(data.scorecards ?? null) })
      .catch(() => { if (!cancelled) setAllowance(null) })
    return () => { cancelled = true }
  }, [canRefresh, isFinal, syncing])

  const loadFromProvider = () => {
    if (!match.externalId || syncing) return
    setSyncing(true)
    setSyncError(null)
    adminApi.syncCricketDataScorecard(match.externalId)
      .then((data) => setSc({ loading: false, data }))
      .catch((e) => setSyncError(errorMessage(e)))
      .finally(() => setSyncing(false))
  }

  const resetTime = allowance && new Date(allowance.resetsAt).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' })
  const adminButton = canRefresh && !isFinal ? (
    <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
      {allowance && (
        <span className="text-xs text-muted">
          {allowance.refreshesLeft > 0
            ? `${allowance.refreshesLeft} ${allowance.refreshesLeft === 1 ? 'refresh' : 'refreshes'} left until ${resetTime}`
            : `No refreshes left until ${resetTime}${allowance.keptForLiveScores > 0 ? '. The rest is kept for live scores' : ''}`}
        </span>
      )}
      <Button type="button" variant="ghost" disabled={syncing || allowance?.refreshesLeft === 0} onClick={loadFromProvider}>
        {syncing ? 'Loading…' : sc.data?.available ? 'Refresh scorecard' : 'Load scorecard'}
      </Button>
    </div>
  ) : null

  if (sc.loading) return <Loading />

  const hasCard = Boolean(sc.data?.available && sc.data.innings?.length)
  const lines = hasCard ? sc.data.innings : state?.snapshot?.lines ?? []
  const innings = providerInnings(match, lines, events)

  if (!innings.length) {
    return (
      <div className="space-y-3">
        <EmptyState>{sc.data?.note || 'No scorecard yet.'}</EmptyState>
        {adminButton && <div className="flex items-center justify-center gap-3">{adminButton}</div>}
        {syncError && <p className="text-center text-sm text-live">{syncError}</p>}
      </div>
    )
  }

  return (
    <div className="space-y-4">
      {(adminButton || hasCard) && (
        <div className="flex flex-wrap items-center justify-between gap-2">
          <p className="text-xs text-muted">
            {hasCard && sc.data.updatedAt && `Updated ${new Date(sc.data.updatedAt).toLocaleString()}`}
            {hasCard && sc.data.finalCard === false && ' during play. The score above may be newer.'}
          </p>
          {adminButton}
        </div>
      )}
      {syncError && <p className="text-sm text-live">{syncError}</p>}
      <ScorecardView innings={innings} live={match.status !== 'COMPLETED'}
        note={hasCard ? 'Fall of wickets is not in the CricketData feed.' : sc.data?.note} />
    </div>
  )
}

export default function ScorecardPage() {
  const { state, events, players, name, teamName, match } = useMatch()
  if (match.source === 'CRICKETDATA' && !state?.innings?.length) {
    return <ProviderScorecard match={match} state={state} events={events ?? []} />
  }
  const innings = state?.innings?.length
    ? simulatedInnings(state, players, name, teamName)
    : providerInnings(match, state?.snapshot?.lines ?? [], events ?? [])
  if (!innings.length) return <EmptyState>No scorecard yet.</EmptyState>
  return <ScorecardView innings={innings} live={match.status !== 'COMPLETED'} />
}
