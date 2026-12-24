import { useMemo, useState } from 'react'
import { Bar, BarChart, CartesianGrid, Legend, Line, LineChart, ReferenceLine, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { Button, Card, EmptyState, ErrorState } from '../components/ui.jsx'
import { useMatch } from '../context/MatchContext.jsx'
import useWinProbability from '../hooks/useWinProbability.js'
import { aiApi } from '../services/api.js'
import { errorMessage } from '../services/apiClient.js'
import { useAuthStore } from '../store/authStore.js'
import { deliveriesFromEvents, deliveryRuns } from '../utils/cricket.js'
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

  if (!balls.length) return <EmptyState>Analytics need ball-by-ball data, which this match does not have yet.</EmptyState>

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
