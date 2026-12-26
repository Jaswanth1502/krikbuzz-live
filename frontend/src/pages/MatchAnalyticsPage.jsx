import { useEffect, useMemo, useState } from 'react'
import { Bar, BarChart, CartesianGrid, Legend, Line, LineChart, ReferenceLine, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { Button, Card, EmptyState, ErrorState, Loading } from '../components/ui.jsx'
import { useMatch } from '../context/MatchContext.jsx'
import useWinProbability from '../hooks/useWinProbability.js'
import { aiApi, matchApi } from '../services/api.js'
import { errorMessage } from '../services/apiClient.js'
import { useAuthStore } from '../store/authStore.js'
import { deliveriesFromEvents, deliveryRuns, oversToBalls, resolveSnapshotLines, snapshotRunRate } from '../utils/cricket.js'
import { useChartColors } from '../utils/chartColors.js'

const tooltipStyle = { background: '#1b211e', border: '1px solid #262e2a', borderRadius: 8, color: '#fff' }

/** Per-over runs and wickets for each innings, computed from stored deliveries. */
function overTable(balls, inningsTeams) {
  const rows = new Map()
  for (const b of balls) {
    const key = b.over + 1
    const row = rows.get(key) ?? { over: key }
    const team = inningsTeams[b.innings]
    if (!team) continue
    row[`${team}_runs`] = (row[`${team}_runs`] ?? 0) + deliveryRuns(b)
    row[`${team}_wkts`] = (row[`${team}_wkts`] ?? 0) + (b.wicketType ? 1 : 0)
    row[`${team}_total`] = b.total
    rows.set(key, row)
  }
  return [...rows.values()].sort((a, b) => a.over - b.over)
}

/** Real-stats analytics derived from CricketData's live match_scorecard (cached in Redis). */
function ProviderScorecardAnalytics({ match, state, colors, user, insight, getInsight }) {
  const [sc, setSc] = useState({ loading: true, data: null })
  const [showTable, setShowTable] = useState(false)
  const [barMode, setBarMode] = useState('batting')

  useEffect(() => {
    let cancelled = false
    const load = () => {
      matchApi.scorecard(match.id)
        .then((data) => { if (!cancelled) setSc({ loading: false, data }) })
        .catch(() => { if (!cancelled) setSc({ loading: false, data: null }) })
    }
    load()
    if (match.status === 'LIVE') {
      const id = setInterval(load, 60000)
      return () => { cancelled = true; clearInterval(id) }
    }
    return () => { cancelled = true }
  }, [match.id, match.status])

  const innings = sc.data?.available
    ? resolveSnapshotLines(match, sc.data.innings ?? []).map((inn) => ({ ...inn, inning: inn.displayLabel }))
    : []
  const snapLines = state?.snapshot?.lines ?? []

  if (sc.loading) return <Loading />

  if (!innings.length && !snapLines.length) {
    return (
      <div className="space-y-4">
        <EmptyState>
          {match.status === 'SCHEDULED'
            ? 'Analytics will appear once the match starts and live scorecard stats come in.'
            : (sc.data?.note || 'No scorecard stats available for this match yet.')}
        </EmptyState>
        <Card title="AI insights" action={user && <Button variant="ghost" onClick={getInsight} disabled={insight.loading}>{insight.loading ? 'Thinking…' : 'Get insights'}</Button>}>
          {!user && <p className="text-sm text-muted">Log in to request Gemini AI insights.</p>}
          {insight.error && <ErrorState message={insight.error} />}
          {insight.data && <p className="whitespace-pre-line text-sm">{insight.data.content}</p>}
          {user && !insight.data && !insight.error && <p className="text-sm text-muted">Insights use only this match's stored data.</p>}
        </Card>
      </div>
    )
  }

  // Fallback to snapshot lines only if detailed scorecard unavailable — keep the exact same 4-card layout
  if (!innings.length) {
    const cleanLines = resolveSnapshotLines(match, snapLines)
    const snapChart = cleanLines.map((l) => ({
      inning: l.displayLabel.replace(/ Inning \d+$/i, ''),
      runs: l.runs,
      runRate: oversToBalls(l.overs) > 0 ? Number(((l.runs * 6) / oversToBalls(l.overs)).toFixed(2)) : 0,
    }))
    return (
      <div className="space-y-4">
        <div className="grid gap-4 lg:grid-cols-2">
          <Card title="Worm: cumulative runs">
            <div className="h-64">
              <ResponsiveContainer>
                <BarChart data={snapChart} margin={{ top: 8, right: 16, bottom: 4, left: -8 }}>
                  <CartesianGrid stroke={colors.grid} vertical={false} />
                  <XAxis dataKey="inning" stroke={colors.axis} tick={{ fontSize: 12 }} />
                  <YAxis stroke={colors.axis} tick={{ fontSize: 12 }} />
                  <Tooltip contentStyle={tooltipStyle} />
                  <Bar dataKey="runs" name="Total runs" fill={colors.home} radius={[4, 4, 0, 0]} isAnimationActive={false} />
                </BarChart>
              </ResponsiveContainer>
            </div>
            <p className="mt-2 text-xs text-faint">Over-by-over Worm curve needs ball-by-ball deliveries; showing total runs from the latest score snapshot.</p>
          </Card>
          <Card title="Manhattan: runs per over">
            <div className="h-64">
              <ResponsiveContainer>
                <BarChart data={snapChart} margin={{ top: 8, right: 16, bottom: 4, left: -8 }}>
                  <CartesianGrid stroke={colors.grid} vertical={false} />
                  <XAxis dataKey="inning" stroke={colors.axis} tick={{ fontSize: 12 }} />
                  <YAxis stroke={colors.axis} tick={{ fontSize: 12 }} />
                  <Tooltip contentStyle={tooltipStyle} />
                  <Bar dataKey="runRate" name="Run rate (per over)" fill={colors.away} radius={[4, 4, 0, 0]} isAnimationActive={false} />
                </BarChart>
              </ResponsiveContainer>
            </div>
            <p className="mt-2 text-xs text-faint">Per-over bars need ball-by-ball deliveries; showing average run rate per over from the latest snapshot.</p>
          </Card>
        </div>
        <Card title={`Win probability: ${match.homeTeam.shortName}`}>
          <p className="text-sm text-muted">
            ML win probability requires ball-by-ball delivery data (20-over matches). {sc.data?.note ? `${sc.data.note}.` : 'CricketData provides score snapshots only on this plan.'}
          </p>
        </Card>
        <Card title="AI insights" action={user && <Button variant="ghost" onClick={getInsight} disabled={insight.loading}>{insight.loading ? 'Thinking…' : 'Get insights'}</Button>}>
          {!user && <p className="text-sm text-muted">Log in to request Gemini AI insights.</p>}
          {insight.error && <ErrorState message={insight.error} />}
          {insight.data && <p className="whitespace-pre-line text-sm">{insight.data.content}</p>}
          {user && !insight.data && !insight.error && <p className="text-sm text-muted">Insights use only this match's stored data.</p>}
        </Card>
      </div>
    )
  }

  const labelFor = (inn) => inn.inning.replace(/ Inning \d+$/i, '')
  const maxBatters = Math.max(...innings.map((inn) => inn.batting?.length ?? 0), 1)
  const palette = [colors.away, colors.home]

  // 1. Worm-style cumulative batting progression across batting order (real batter runs!)
  const wormRows = []
  const runningTotals = innings.map(() => 0)
  for (let i = 0; i < maxBatters; i++) {
    const row = { pos: i + 1 }
    innings.forEach((inn, idx) => {
      const b = inn.batting?.[i]
      if (b) {
        runningTotals[idx] += b.runs
        row[`inn_${idx}_total`] = runningTotals[idx]
        row[`inn_${idx}_runs`] = b.runs
        row[`inn_${idx}_name`] = b.name
      }
    })
    wormRows.push(row)
  }

  // 2. Manhattan-style per-batter runs or per-bowler wickets
  const bowlingRows = []
  const maxBowlers = Math.max(...innings.map((inn) => inn.bowling?.length ?? 0), 0)
  for (let i = 0; i < maxBowlers; i++) {
    const row = { slot: `#${i + 1}` }
    innings.forEach((inn, idx) => {
      const bw = inn.bowling?.[i]
      if (bw) {
        row[`inn_${idx}_wkts`] = bw.wickets
        row[`inn_${idx}_eco`] = Number(bw.economy)
        row[`inn_${idx}_name`] = bw.name
      }
    })
    bowlingRows.push(row)
  }

  // 3. Real team breakdown (4s, 6s, running/extras, boundaries %, RR)
  const breakdown = innings.map((inn) => {
    const fours = (inn.batting ?? []).reduce((s, b) => s + b.fours, 0)
    const sixes = (inn.batting ?? []).reduce((s, b) => s + b.sixes, 0)
    const boundaryRuns = fours * 4 + sixes * 6
    const balls = (inn.batting ?? []).reduce((s, b) => s + b.balls, 0)
    const totalRuns = inn.runs ?? 0
    const otherRuns = Math.max(0, totalRuns - boundaryRuns)
    const rr = snapshotRunRate(totalRuns, inn.overs)
    const topBatter = [...(inn.batting ?? [])].sort((a, b) => b.runs - a.runs)[0]
    const topBowler = [...(inn.bowling ?? [])].sort((a, b) => b.wickets - a.wickets || a.economy - b.economy)[0]
    return {
      team: labelFor(inn),
      inning: inn.inning,
      score: `${totalRuns}/${inn.wickets ?? 0}`,
      overs: inn.overs || '–',
      rr,
      fours,
      sixes,
      boundaryRuns,
      boundaryPct: totalRuns > 0 ? Math.round((boundaryRuns / totalRuns) * 100) : 0,
      otherRuns,
      sr: balls > 0 ? ((totalRuns * 100) / balls).toFixed(1) : '–',
      extras: inn.extras ?? 0,
      topBatter,
      topBowler,
    }
  })

  return (
    <div className="space-y-4">
      <div className="grid gap-4 lg:grid-cols-2">
        <Card
          title="Worm: cumulative runs by batting order"
          action={<button type="button" className="text-xs text-muted underline" onClick={() => setShowTable(!showTable)}>{showTable ? 'Hide' : 'Show'} table</button>}
        >
          <div className="h-64">
            <ResponsiveContainer>
              <LineChart data={wormRows} margin={{ top: 8, right: 16, bottom: 4, left: -8 }}>
                <CartesianGrid stroke={colors.grid} vertical={false} />
                <XAxis dataKey="pos" stroke={colors.axis} tick={{ fontSize: 12 }} label={{ value: 'Batter #', position: 'insideBottomRight', offset: -2, fill: colors.axis, fontSize: 11 }} />
                <YAxis stroke={colors.axis} tick={{ fontSize: 12 }} />
                <Tooltip contentStyle={tooltipStyle}
                  formatter={(v, name, item) => {
                    const idx = String(item.dataKey).split('_')[1]
                    const batter = item.payload[`inn_${idx}_name`]
                    const r = item.payload[`inn_${idx}_runs`]
                    return [`${v} total (${batter}: ${r})`, name]
                  }}
                />
                <Legend />
                {innings.map((inn, idx) => (
                  <Line key={idx} type="monotone" dataKey={`inn_${idx}_total`} name={labelFor(inn)} stroke={palette[idx % palette.length]} strokeWidth={2} dot={{ r: 3 }} connectNulls isAnimationActive={false} />
                ))}
              </LineChart>
            </ResponsiveContainer>
          </div>
        </Card>

        <Card
          title={barMode === 'batting' ? 'Manhattan: runs by batter position' : 'Bowling: wickets by bowler'}
          action={
            <div className="flex gap-1 text-xs">
              <button type="button" onClick={() => setBarMode('batting')} className={`rounded px-2 py-0.5 ${barMode === 'batting' ? 'bg-accent text-on-accent' : 'bg-raised text-soft'}`}>Batting</button>
              <button type="button" onClick={() => setBarMode('bowling')} className={`rounded px-2 py-0.5 ${barMode === 'bowling' ? 'bg-accent text-on-accent' : 'bg-raised text-soft'}`}>Bowling</button>
            </div>
          }
        >
          <div className="h-64">
            <ResponsiveContainer>
              {barMode === 'batting' ? (
                <BarChart data={wormRows} margin={{ top: 8, right: 16, bottom: 4, left: -8 }} barGap={2}>
                  <CartesianGrid stroke={colors.grid} vertical={false} />
                  <XAxis dataKey="pos" stroke={colors.axis} tick={{ fontSize: 12 }} />
                  <YAxis stroke={colors.axis} tick={{ fontSize: 12 }} allowDecimals={false} />
                  <Tooltip contentStyle={tooltipStyle} cursor={{ fill: 'rgba(255,255,255,0.04)' }}
                    formatter={(v, name, item) => {
                      const idx = String(item.dataKey).split('_')[1]
                      return [`${v} runs (${item.payload[`inn_${idx}_name`] ?? ''})`, name]
                    }}
                  />
                  <Legend />
                  {innings.map((inn, idx) => (
                    <Bar key={idx} dataKey={`inn_${idx}_runs`} name={labelFor(inn)} fill={palette[idx % palette.length]} radius={[4, 4, 0, 0]} isAnimationActive={false} />
                  ))}
                </BarChart>
              ) : (
                <BarChart data={bowlingRows} margin={{ top: 8, right: 16, bottom: 4, left: -8 }} barGap={2}>
                  <CartesianGrid stroke={colors.grid} vertical={false} />
                  <XAxis dataKey="slot" stroke={colors.axis} tick={{ fontSize: 12 }} />
                  <YAxis stroke={colors.axis} tick={{ fontSize: 12 }} allowDecimals={false} />
                  <Tooltip contentStyle={tooltipStyle} cursor={{ fill: 'rgba(255,255,255,0.04)' }}
                    formatter={(v, name, item) => {
                      const idx = String(item.dataKey).split('_')[1]
                      return [`${v} wkt, eco ${item.payload[`inn_${idx}_eco`] ?? '–'} (${item.payload[`inn_${idx}_name`] ?? ''})`, name]
                    }}
                  />
                  <Legend />
                  {innings.map((inn, idx) => (
                    <Bar key={idx} dataKey={`inn_${idx}_wkts`} name={`${labelFor(inn)} bowled against`} fill={palette[idx % palette.length]} radius={[4, 4, 0, 0]} isAnimationActive={false} />
                  ))}
                </BarChart>
              )}
            </ResponsiveContainer>
          </div>
        </Card>
      </div>

      {showTable && (
        <Card title="Batting order cumulative table">
          <div className="max-h-72 overflow-auto">
            <table className="w-full text-sm">
              <thead className="text-left text-muted">
                <tr>
                  <th className="py-1">#</th>
                  {innings.map((inn, idx) => (
                    <th key={idx} className="py-1 text-right">{labelFor(inn)} (batter · runs · cum.)</th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {wormRows.map((row) => (
                  <tr key={row.pos} className="border-t border-line">
                    <td className="py-1.5 text-muted">{row.pos}</td>
                    {innings.map((_, idx) => (
                      <td key={idx} className="py-1.5 text-right tabular-nums">
                        {row[`inn_${idx}_name`] ? `${row[`inn_${idx}_name`]} · ${row[`inn_${idx}_runs`]} · ${row[`inn_${idx}_total`]}` : '–'}
                      </td>
                    ))}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </Card>
      )}

      <Card title="Team comparison & scoring breakdown">
        <div className="grid gap-4 lg:grid-cols-2">
          <div className="h-56">
            <ResponsiveContainer>
              <BarChart data={breakdown} margin={{ top: 8, right: 16, bottom: 4, left: -8 }}>
                <CartesianGrid stroke={colors.grid} vertical={false} />
                <XAxis dataKey="team" stroke={colors.axis} tick={{ fontSize: 12 }} />
                <YAxis stroke={colors.axis} tick={{ fontSize: 12 }} />
                <Tooltip contentStyle={tooltipStyle} />
                <Legend />
                <Bar dataKey="boundaryRuns" stackId="a" name="Boundary runs (4s+6s)" fill={colors.home} isAnimationActive={false} />
                <Bar dataKey="otherRuns" stackId="a" name="Running & Extras" fill={colors.away} radius={[4, 4, 0, 0]} isAnimationActive={false} />
              </BarChart>
            </ResponsiveContainer>
          </div>
          <div className="grid gap-3 sm:grid-cols-2">
            {breakdown.map((b) => (
              <div key={b.inning} className="space-y-1.5 rounded-xl bg-raised p-3.5 ring-1 ring-line text-sm">
                <div className="font-semibold text-accent-text">{b.team}</div>
                <div className="kb-display text-2xl tabular-nums">{b.score} <span className="font-sans text-xs font-normal text-muted">({b.overs} ov · RR {b.rr})</span></div>
                <div className="text-xs text-soft">
                  4s: <strong>{b.fours}</strong> · 6s: <strong>{b.sixes}</strong> · Boundary %: <strong>{b.boundaryPct}%</strong>
                </div>
                <div className="text-xs text-soft">Team SR: <strong>{b.sr}</strong> · Extras: <strong>{b.extras}</strong></div>
                {b.topBatter && (
                  <div className="pt-1 text-xs text-muted">
                    Top batter: <span className="text-ink">{b.topBatter.name}</span> ({b.topBatter.runs} off {b.topBatter.balls})
                  </div>
                )}
                {b.topBowler && (
                  <div className="text-xs text-muted">
                    Top bowler vs: <span className="text-ink">{b.topBowler.name}</span> ({b.topBowler.wickets}/{b.topBowler.runs})
                  </div>
                )}
              </div>
            ))}
          </div>
        </div>
        <p className="mt-3 text-xs text-faint">
          Built from live CricketData scorecard statistics ({sc.data?.updatedAt ? `updated ${new Date(sc.data.updatedAt).toLocaleTimeString()}` : ''}{match.status === 'LIVE' ? ' · auto-refreshes every 60s' : ''}). Over-by-over curves and ML win probability require ball-by-ball feeds, which CricketData does not provide for this match.
        </p>
      </Card>

      <Card title="AI insights" action={user && <Button variant="ghost" onClick={getInsight} disabled={insight.loading}>{insight.loading ? 'Thinking…' : 'Get insights'}</Button>}>
        {!user && <p className="text-sm text-muted">Log in to request Gemini AI insights.</p>}
        {insight.error && <ErrorState message={insight.error} />}
        {insight.data && <p className="whitespace-pre-line text-sm">{insight.data.content}</p>}
        {user && !insight.data && !insight.error && <p className="text-sm text-muted">Insights use only this match's stored data.</p>}
      </Card>
    </div>
  )
}

export default function MatchAnalyticsPage() {
  const colors = useChartColors()
  const { match, state, events } = useMatch()
  const win = useWinProbability(match.id)
  const user = useAuthStore((s) => s.user)
  const [insight, setInsight] = useState({})
  const [showTable, setShowTable] = useState(false)
  const balls = useMemo(() => deliveriesFromEvents(events), [events])
  const home = match.homeTeam
  const away = match.awayTeam
  const inningsTeams = Object.fromEntries((state?.innings ?? []).map((i) => [i.number, i.battingTeamId === home.id ? 'home' : 'away']))
  const overs = useMemo(() => overTable(balls, inningsTeams), [balls, inningsTeams]) // eslint-disable-line react-hooks/exhaustive-deps
  const bySeq = useMemo(() => Object.fromEntries(balls.map((b) => [b.sequence, b])), [balls])
  const winSeries = (win.data?.series ?? []).map((p) => ({ ...p, pct: Math.round(p.homeWinProbability * 1000) / 10, label: bySeq[p.sequence] ? `${bySeq[p.sequence].innings === 1 ? '1st' : '2nd'} inns ${bySeq[p.sequence].over}.${bySeq[p.sequence].ball}` : `#${p.sequence}` }))

  const getInsight = async () => {
    setInsight({ loading: true })
    try {
      setInsight({ data: await aiApi.insights(match.id) })
    } catch (e) {
      setInsight({ error: errorMessage(e) })
    }
  }

  if (!balls.length) {
    return (
      <ProviderScorecardAnalytics
        match={match}
        state={state}
        colors={colors}
        user={user}
        insight={insight}
        getInsight={getInsight}
      />
    )
  }

  const series = [['home', home, colors.home], ['away', away, colors.away]].filter(([k]) => Object.values(inningsTeams).includes(k))

  return (
    <div className="space-y-4">
      <div className="grid gap-4 lg:grid-cols-2">
        <Card title="Worm: cumulative runs" action={<button type="button" className="text-xs text-muted underline" onClick={() => setShowTable(!showTable)}>{showTable ? 'Hide' : 'Show'} table</button>}>
          <div className="h-64">
            <ResponsiveContainer>
              <LineChart data={overs} margin={{ top: 8, right: 16, bottom: 4, left: -8 }}>
                <CartesianGrid stroke={colors.grid} vertical={false} />
                <XAxis dataKey="over" stroke={colors.axis} tick={{ fontSize: 12 }} label={{ value: 'Over', position: 'insideBottomRight', offset: -2, fill: colors.axis, fontSize: 11 }} />
                <YAxis stroke={colors.axis} tick={{ fontSize: 12 }} />
                <Tooltip contentStyle={tooltipStyle} />
                <Legend />
                {series.map(([k, t, c]) => <Line key={k} type="monotone" dataKey={`${k}_total`} name={t.shortName} stroke={c} strokeWidth={2} dot={false} connectNulls isAnimationActive={false} />)}
              </LineChart>
            </ResponsiveContainer>
          </div>
        </Card>
        <Card title="Manhattan: runs per over">
          <div className="h-64">
            <ResponsiveContainer>
              <BarChart data={overs} margin={{ top: 8, right: 16, bottom: 4, left: -8 }} barGap={2}>
                <CartesianGrid stroke={colors.grid} vertical={false} />
                <XAxis dataKey="over" stroke={colors.axis} tick={{ fontSize: 12 }} />
                <YAxis stroke={colors.axis} tick={{ fontSize: 12 }} allowDecimals={false} />
                <Tooltip contentStyle={tooltipStyle} cursor={{ fill: 'rgba(255,255,255,0.04)' }}
                  formatter={(v, n, item) => [`${v} runs, ${item.payload[String(item.dataKey).replace('_runs', '_wkts')] ?? 0} wkt`, n]} />
                <Legend />
                {series.map(([k, t, c]) => <Bar key={k} dataKey={`${k}_runs`} name={t.shortName} fill={c} radius={[4, 4, 0, 0]} isAnimationActive={false} />)}
              </BarChart>
            </ResponsiveContainer>
          </div>
        </Card>
      </div>

      {showTable && (
        <Card title="Per-over table">
          <div className="max-h-72 overflow-auto">
            <table className="w-full text-sm">
              <thead className="text-left text-muted"><tr><th>Over</th>{series.map(([k, t]) => <th key={k} className="text-right">{t.shortName} runs / wkts / total</th>)}</tr></thead>
              <tbody>{overs.map((o) => (
                <tr key={o.over} className="border-t border-line"><td>{o.over}</td>
                  {series.map(([k]) => <td key={k} className="text-right">{o[`${k}_runs`] ?? '–'} / {o[`${k}_wkts`] ?? '–'} / {o[`${k}_total`] ?? '–'}</td>)}</tr>
              ))}</tbody>
            </table>
          </div>
        </Card>
      )}

      <Card title={`Win probability: ${home.shortName}`}>
        {win.data?.available ? (
          <>
            <div className="h-64">
              <ResponsiveContainer>
                <LineChart data={winSeries} margin={{ top: 8, right: 16, bottom: 4, left: -8 }}>
                  <CartesianGrid stroke={colors.grid} vertical={false} />
                  <XAxis dataKey="label" stroke={colors.axis} tick={{ fontSize: 11 }} minTickGap={40} />
                  <YAxis domain={[0, 100]} stroke={colors.axis} tick={{ fontSize: 12 }} unit="%" />
                  <ReferenceLine y={50} stroke={colors.axis} strokeDasharray="4 4" />
                  <Tooltip contentStyle={tooltipStyle} formatter={(v) => [`${v}%`, `${home.shortName} to win`]} />
                  <Line type="stepAfter" dataKey="pct" stroke={colors.home} strokeWidth={2} dot={false} isAnimationActive={false} />
                </LineChart>
              </ResponsiveContainer>
            </div>
            <p className="mt-2 text-xs text-faint">{win.data.note} · model {win.data.modelVersion}</p>
            <h3 className="mt-4 text-sm font-semibold text-soft">Turning points</h3>
            {win.data.turningPoints?.length ? (
              <ul className="mt-2 space-y-1 text-sm">
                {win.data.turningPoints.map((t) => {
                  const b = bySeq[t.sequence]
                  return (
                    <li key={t.sequence}>
                      {b ? `Innings ${b.innings}, ${b.over}.${b.ball}${b.wicketType ? ' (wicket)' : b.batRuns >= 4 ? ` (${b.batRuns})` : ''}` : `Event ${t.sequence}`}:
                      {' '}{home.shortName} {Math.round(t.before * 100)}% → {Math.round(t.after * 100)}%
                    </li>
                  )
                })}
              </ul>
            ) : <p className="text-sm text-muted">No swing of 8 points or more yet.</p>}
            <p className="mt-1 text-xs text-faint">Turning points are the biggest swings in the model's probability; they are not separately evaluated.</p>
          </>
        ) : <p className="text-sm text-muted">{win.data?.note ?? win.error ?? 'Loading…'}</p>}
      </Card>

      <Card title="AI insights" action={user && <Button variant="ghost" onClick={getInsight} disabled={insight.loading}>{insight.loading ? 'Thinking…' : 'Get insights'}</Button>}>
        {!user && <p className="text-sm text-muted">Log in to request AI insights.</p>}
        {insight.error && <ErrorState message={insight.error} />}
        {insight.data && <p className="whitespace-pre-line text-sm">{insight.data.content}</p>}
        {user && !insight.data && !insight.error && <p className="text-sm text-muted">Insights use only this match's stored data.</p>}
      </Card>
    </div>
  )
}
