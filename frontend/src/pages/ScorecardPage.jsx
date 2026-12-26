import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { Button, Card, EmptyState, Loading } from '../components/ui.jsx'
import { useMatch } from '../context/MatchContext.jsx'
import { adminApi, matchApi } from '../services/api.js'
import { errorMessage } from '../services/apiClient.js'
import { useAuthStore, isAdmin } from '../store/authStore.js'
import { economy, oversText, snapshotRunRate, strikeRate, titleCase } from '../utils/cricket.js'
import { scorecardInnings } from '../utils/snapshots.js'

function dismissalText(b, name) {
  if (!b.out) return 'not out'
  const how = titleCase(b.dismissal)
  return b.dismissedBy ? `${how} (b ${name(b.dismissedBy)})` : how
}

function ProviderScorecard({ match, state, events }) {
  const user = useAuthStore((s) => s.user)
  const admin = isAdmin(user)
  const [sc, setSc] = useState({ loading: true, data: null })
  const [syncing, setSyncing] = useState(false)
  const [syncError, setSyncError] = useState(null)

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

  const loadFromProvider = () => {
    if (!match.externalId || syncing) return
    setSyncing(true)
    setSyncError(null)
    adminApi.syncCricketDataScorecard(match.externalId)
      .then((data) => setSc({ loading: false, data }))
      .catch((e) => setSyncError(errorMessage(e)))
      .finally(() => setSyncing(false))
  }

  const adminButton = admin && match.externalId && match.status !== 'SCHEDULED' ? (
    <Button type="button" variant="ghost" disabled={syncing} onClick={loadFromProvider}>
      {syncing ? 'Loading…' : sc.data?.available ? 'Refresh scorecard' : 'Load scorecard'}
    </Button>
  ) : null

  if (sc.loading) return <Loading />

  const hasCard = Boolean(sc.data?.available && sc.data.innings?.length)
  const lines = hasCard ? sc.data.innings : state?.snapshot?.lines ?? []
  const innings = scorecardInnings(match, lines, events)
  const result = match.resultText || sc.data?.statusText || state?.snapshot?.statusText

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
      {innings.map((inn, i) => <ProviderInnings key={`${inn.title}-${i}`} inn={inn} hasCard={hasCard} />)}
      <p className="text-xs text-muted">
        {hasCard ? 'Fall of wickets and dot balls are not in the CricketData feed.' : sc.data?.note}
      </p>
      {result && <p className="font-semibold text-accent-text">{result}</p>}
    </div>
  )
}

/** One innings of a real match, laid out like an innings of a demo match. */
function ProviderInnings({ inn, hasCard }) {
  const wides = (inn.bowling ?? []).reduce((n, b) => n + b.wides, 0)
  const noBalls = (inn.bowling ?? []).reduce((n, b) => n + b.noBalls, 0)
  const showSplit = inn.bowling?.length > 0 && wides + noBalls <= inn.extras
  const target = inn.target ? <> · Target {inn.target}</> : null
  return (
    <Card title={`${inn.title} · ${inn.runs}/${inn.wickets ?? 0}${inn.overs ? ` (${inn.overs} ov)` : ''}`}>
      {!hasCard && <p className="text-sm text-soft">Run rate {snapshotRunRate(inn.runs, inn.overs)}{target}</p>}
      {inn.batting?.length > 0 && (
        <div className="overflow-x-auto">
          <table className="w-full min-w-[520px] text-sm">
            <thead className="text-left text-muted">
              <tr><th className="py-1">Batter</th><th></th><th className="text-right">R</th><th className="text-right">B</th><th className="text-right">4s</th><th className="text-right">6s</th><th className="text-right">SR</th></tr>
            </thead>
            <tbody>
              {inn.batting.map((b, i) => (
                <tr key={b.name + i} className="border-t border-line">
                  <td className="py-1.5">{b.name}</td>
                  <td className="text-xs text-muted">{b.dismissal || (b.notOut ? 'not out' : '')}</td>
                  <td className="text-right font-semibold">{b.runs}</td><td className="text-right">{b.balls}</td>
                  <td className="text-right">{b.fours}</td><td className="text-right">{b.sixes}</td><td className="text-right">{strikeRate(b.runs, b.balls)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {hasCard && (inn.extras != null || target) && (
        <p className="mt-2 text-sm text-soft">
          {inn.extras != null && <>Extras {inn.extras}{showSplit && ` (wd ${wides}, nb ${noBalls})`}</>}
          {target}
        </p>
      )}
      {inn.bowling?.length > 0 && (
        <div className="mt-4 overflow-x-auto">
          <table className="w-full min-w-[520px] text-sm">
            <thead className="text-left text-muted">
              <tr><th className="py-1">Bowler</th><th className="text-right">O</th><th className="text-right">M</th><th className="text-right">R</th><th className="text-right">W</th><th className="text-right">Econ</th><th className="text-right">Wd/Nb</th></tr>
            </thead>
            <tbody>
              {inn.bowling.map((b, i) => (
                <tr key={b.name + i} className="border-t border-line">
                  <td className="py-1.5">{b.name}</td>
                  <td className="text-right">{b.overs}</td><td className="text-right">{b.maidens}</td>
                  <td className="text-right">{b.runs}</td><td className="text-right font-semibold">{b.wickets}</td>
                  <td className="text-right">{Number(b.economy).toFixed(2)}</td><td className="text-right">{b.wides}/{b.noBalls}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </Card>
  )
}

export default function ScorecardPage() {
  const { state, events, name, teamName, match } = useMatch()
  if (!state?.innings?.length) {
    if (match.source === 'CRICKETDATA') {
      return <ProviderScorecard match={match} state={state} events={events ?? []} />
    }
    const snapLines = state?.snapshot?.lines ?? []
    if (!snapLines.length) return <EmptyState>No scorecard yet.</EmptyState>
    return (
      <Card title="Innings scorecard summary">
        <div className="overflow-x-auto">
          <table className="w-full text-sm">
            <thead className="text-left text-muted">
              <tr>
                <th className="py-1.5">Innings</th>
                <th className="text-right">Runs</th>
                <th className="text-right">Wickets</th>
                <th className="text-right">Overs</th>
                <th className="text-right">Run Rate</th>
              </tr>
            </thead>
            <tbody>
              {snapLines.map((l, idx) => (
                <tr key={idx} className="border-t border-line">
                  <td className="py-2 font-medium">{l.inning}</td>
                  <td className="text-right font-bold tabular-nums">{l.runs}</td>
                  <td className="text-right tabular-nums">{l.wickets}</td>
                  <td className="text-right tabular-nums text-soft">{l.overs || '–'}</td>
                  <td className="text-right tabular-nums text-soft">{snapshotRunRate(l.runs, l.overs)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Card>
    )
  }

  return (
    <div className="space-y-4">
      {state.innings.map((inn) => (
        <Card key={inn.number} title={`${teamName(inn.battingTeamId)} · ${inn.runs}/${inn.wickets} (${oversText(inn.legalBalls)} ov)${inn.completed ? '' : ' · in progress'}`}>
          <div className="overflow-x-auto">
            <table className="w-full min-w-[520px] text-sm">
              <thead className="text-left text-muted">
                <tr><th className="py-1">Batter</th><th></th><th className="text-right">R</th><th className="text-right">B</th><th className="text-right">4s</th><th className="text-right">6s</th><th className="text-right">SR</th></tr>
              </thead>
              <tbody>
                {inn.battingOrder.map((id) => {
                  const b = inn.batters[id]
                  return (
                    <tr key={id} className="border-t border-line">
                      <td className="py-1.5"><Link to={`/players/${id}`} className="hover:text-accent-text">{name(id)}</Link>{id === inn.strikerId && !inn.completed ? ' *' : ''}</td>
                      <td className="text-xs text-muted">{dismissalText(b, name)}</td>
                      <td className="text-right font-semibold">{b.runs}</td><td className="text-right">{b.balls}</td>
                      <td className="text-right">{b.fours}</td><td className="text-right">{b.sixes}</td><td className="text-right">{strikeRate(b.runs, b.balls)}</td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
          <p className="mt-2 text-sm text-soft">
            Extras {inn.extras.wides + inn.extras.noBalls + inn.extras.byes + inn.extras.legByes + inn.extras.penalty}
            {' '}(wd {inn.extras.wides}, nb {inn.extras.noBalls}, b {inn.extras.byes}, lb {inn.extras.legByes})
            {inn.target && <> · Target {inn.target}</>}
          </p>
          {inn.fallOfWickets.length > 0 && (
            <p className="mt-1 text-xs text-muted">
              Fall of wickets: {inn.fallOfWickets.map((f) => `${f.runs}-${f.wicket} (${name(f.batterId)}, ${f.overs})`).join(', ')}
            </p>
          )}
          <div className="mt-4 overflow-x-auto">
            <table className="w-full min-w-[520px] text-sm">
              <thead className="text-left text-muted">
                <tr><th className="py-1">Bowler</th><th className="text-right">O</th><th className="text-right">M</th><th className="text-right">R</th><th className="text-right">W</th><th className="text-right">Econ</th><th className="text-right">Dots</th><th className="text-right">Wd/Nb</th></tr>
              </thead>
              <tbody>
                {inn.bowlingOrder.map((id) => {
                  const b = inn.bowlers[id]
                  return (
                    <tr key={id} className="border-t border-line">
                      <td className="py-1.5"><Link to={`/players/${id}`} className="hover:text-accent-text">{name(id)}</Link></td>
                      <td className="text-right">{oversText(b.legalBalls)}</td><td className="text-right">{b.maidens}</td>
                      <td className="text-right">{b.runsConceded}</td><td className="text-right font-semibold">{b.wickets}</td>
                      <td className="text-right">{economy(b.runsConceded, b.legalBalls)}</td><td className="text-right">{b.dots}</td><td className="text-right">{b.wides}/{b.noBalls}</td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        </Card>
      ))}
      {match.resultText && <p className="font-semibold text-accent-text">{match.resultText}</p>}
    </div>
  )
}
