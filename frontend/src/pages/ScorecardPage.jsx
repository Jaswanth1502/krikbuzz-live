import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { Button, Card, EmptyState, Loading } from '../components/ui.jsx'
import { useMatch } from '../context/MatchContext.jsx'
import { adminApi, matchApi } from '../services/api.js'
import { errorMessage } from '../services/apiClient.js'
import { useAuthStore, isAdmin } from '../store/authStore.js'
import { economy, oversText, resolveSnapshotLines, snapshotRunRate, strikeRate, titleCase } from '../utils/cricket.js'

function dismissalText(b, name) {
  if (!b.out) return 'not out'
  const how = titleCase(b.dismissal)
  return b.dismissedBy ? `${how} (b ${name(b.dismissedBy)})` : how
}

function ProviderScorecard({ match, state }) {
  const user = useAuthStore((s) => s.user)
  const admin = isAdmin(user)
  const [sc, setSc] = useState({ loading: true, data: null })
  const [syncing, setSyncing] = useState(false)
  const [syncError, setSyncError] = useState(null)
  const [activeInn, setActiveInn] = useState(0)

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

  const innings = sc.data?.available
    ? resolveSnapshotLines(match, sc.data.innings ?? []).map((inn) => ({ ...inn, inning: inn.displayLabel }))
    : []
  if (!innings.length) {
    const snapLines = state?.snapshot?.lines ?? []
    if (!snapLines.length) {
      return (
        <div className="space-y-3">
          <EmptyState>{sc.data?.note || 'No scorecard yet.'}</EmptyState>
          {adminButton && <div className="flex items-center justify-center gap-3">{adminButton}</div>}
          {syncError && <p className="text-center text-sm text-live">{syncError}</p>}
        </div>
      )
    }
    return (
      <Card title="Innings scorecard summary" action={adminButton}>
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
        {(match.resultText || state?.snapshot?.statusText) && (
          <p className="mt-3 font-semibold text-accent-text">{match.resultText || state.snapshot.statusText}</p>
        )}
        {sc.data?.note && <p className="mt-2 text-xs text-muted">{sc.data.note}</p>}
        {syncError && <p className="mt-2 text-sm text-live">{syncError}</p>}
      </Card>
    )
  }

  const visibleInnings = activeInn === -1 ? innings : [innings[Math.min(activeInn, innings.length - 1)]]

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap gap-2">
          {innings.map((inn, i) => (
            <button
              key={inn.inning + i}
              type="button"
              onClick={() => setActiveInn(i)}
              className={`rounded-full px-3.5 py-1 text-sm font-medium ${activeInn === i ? 'bg-accent text-on-accent' : 'bg-raised text-soft hover:bg-raised-2'}`}
            >
              {inn.inning.replace(/ Inning \d+$/i, '')} · {inn.runs}/{inn.wickets ?? 0} ({inn.overs || '–'})
            </button>
          ))}
          {innings.length > 1 && (
            <button
              type="button"
              onClick={() => setActiveInn(-1)}
              className={`rounded-full px-3.5 py-1 text-sm font-medium ${activeInn === -1 ? 'bg-accent text-on-accent' : 'bg-raised text-soft hover:bg-raised-2'}`}
            >
              Both innings
            </button>
          )}
        </div>
        <div className="flex flex-wrap items-center gap-3">
          {sc.data?.updatedAt && (
            <span className="text-xs text-muted">
              Updated {new Date(sc.data.updatedAt).toLocaleString()}
              {match.status === 'LIVE' ? ' · refreshes every 60s' : ''}
            </span>
          )}
          {adminButton}
        </div>
      </div>
      {syncError && <p className="text-sm text-live">{syncError}</p>}

      {visibleInnings.map((inn, idx) => (
        <Card
          key={inn.inning + idx}
          title={`${inn.inning} · ${inn.runs}/${inn.wickets ?? 0}${inn.overs ? ` (${inn.overs} ov)` : ''}`}
          action={inn.overs ? <span className="text-xs font-medium text-muted">CRR {snapshotRunRate(inn.runs, inn.overs)}</span> : null}
        >
          <div className="overflow-x-auto">
            <table className="w-full min-w-[580px] text-sm">
              <thead className="border-b border-line text-left text-xs uppercase tracking-wide text-muted">
                <tr>
                  <th className="py-2">Batter</th>
                  <th className="py-2">Dismissal</th>
                  <th className="py-2 text-right">R</th>
                  <th className="py-2 text-right">B</th>
                  <th className="py-2 text-right">4s</th>
                  <th className="py-2 text-right">6s</th>
                  <th className="py-2 text-right">SR</th>
                </tr>
              </thead>
              <tbody>
                {inn.batting.map((b, bi) => (
                  <tr key={b.name + bi} className="border-b border-line/70 last:border-0">
                    <td className={`py-2 font-medium ${b.notOut ? 'text-accent-text' : ''}`}>
                      {b.name}{b.notOut ? ' *' : ''}
                    </td>
                    <td className="py-2 text-xs text-muted">{b.dismissal || (b.notOut ? 'not out' : '')}</td>
                    <td className="py-2 text-right font-bold tabular-nums">{b.runs}</td>
                    <td className="py-2 text-right tabular-nums text-soft">{b.balls}</td>
                    <td className="py-2 text-right tabular-nums text-soft">{b.fours}</td>
                    <td className="py-2 text-right tabular-nums text-soft">{b.sixes}</td>
                    <td className="py-2 text-right tabular-nums text-soft">{b.balls ? Number(b.strikeRate).toFixed(1) : '–'}</td>
                  </tr>
                ))}
                {inn.extras != null && (
                  <tr className="border-t border-line bg-raised/40 text-soft">
                    <td className="py-2 font-medium">Extras</td>
                    <td className="py-2 text-xs text-muted">wd, nb, b, lb, p</td>
                    <td className="py-2 text-right font-semibold tabular-nums" colSpan={5}>{inn.extras}</td>
                  </tr>
                )}
                <tr className="border-t-2 border-line font-bold">
                  <td className="py-2">Total</td>
                  <td className="py-2 text-xs font-normal text-muted">
                    {inn.wickets != null ? `${inn.wickets} wkts` : ''}
                    {inn.overs ? `, ${inn.overs} ov` : ''}
                  </td>
                  <td className="py-2 text-right tabular-nums" colSpan={5}>
                    {inn.runs}/{inn.wickets ?? 0}
                    {inn.overs ? <span className="ml-2 text-xs font-normal text-muted">(RR {snapshotRunRate(inn.runs, inn.overs)})</span> : null}
                  </td>
                </tr>
              </tbody>
            </table>
          </div>

          {inn.bowling?.length > 0 && (
            <div className="mt-5 overflow-x-auto">
              <table className="w-full min-w-[560px] text-sm">
                <thead className="border-b border-line text-left text-xs uppercase tracking-wide text-muted">
                  <tr>
                    <th className="py-2">Bowler</th>
                    <th className="py-2 text-right">O</th>
                    <th className="py-2 text-right">M</th>
                    <th className="py-2 text-right">R</th>
                    <th className="py-2 text-right">W</th>
                    <th className="py-2 text-right">Econ</th>
                    <th className="py-2 text-right">WD</th>
                    <th className="py-2 text-right">NB</th>
                  </tr>
                </thead>
                <tbody>
                  {inn.bowling.map((bw, bwi) => (
                    <tr key={bw.name + bwi} className="border-b border-line/70 last:border-0">
                      <td className="py-2 font-medium">{bw.name}</td>
                      <td className="py-2 text-right tabular-nums text-soft">{bw.overs}</td>
                      <td className="py-2 text-right tabular-nums text-soft">{bw.maidens}</td>
                      <td className="py-2 text-right tabular-nums text-soft">{bw.runs}</td>
                      <td className="py-2 text-right font-bold tabular-nums">{bw.wickets}</td>
                      <td className="py-2 text-right tabular-nums text-soft">{Number(bw.economy).toFixed(2)}</td>
                      <td className="py-2 text-right tabular-nums text-muted">{bw.wides}</td>
                      <td className="py-2 text-right tabular-nums text-muted">{bw.noBalls}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </Card>
      ))}

      {(sc.data?.statusText || match.resultText) && (
        <p className="font-semibold text-accent-text">{match.resultText || sc.data.statusText}</p>
      )}
    </div>
  )
}

export default function ScorecardPage() {
  const { state, name, teamName, match } = useMatch()
  if (!state?.innings?.length) {
    if (match.source === 'CRICKETDATA') {
      return <ProviderScorecard match={match} state={state} />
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
