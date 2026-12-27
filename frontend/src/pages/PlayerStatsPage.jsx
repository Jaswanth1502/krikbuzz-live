import { useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import CareerTables from '../components/CareerTables.jsx'
import PlayerOverview from '../components/PlayerOverview.jsx'
import { AsyncBlock, Card, ErrorState, Loading } from '../components/ui.jsx'
import useAsync from '../hooks/useAsync.js'
import { playerApi } from '../services/api.js'
import { economy, oversText, strikeRate } from '../utils/cricket.js'
import { playerSubtitle } from '../utils/players.js'
import { useChartColors } from '../utils/chartColors.js'

function Stat({ label, value }) {
  return (
    <div className="rounded-lg bg-raised px-3 py-2">
      <div className="text-xs text-muted">{label}</div>
      <div className="text-xl font-bold tabular-nums">{value ?? '–'}</div>
    </div>
  )
}

export default function PlayerStatsPage() {
  const id = Number(useParams().playerId)
  const player = useAsync(() => playerApi.get(id), [id])
  const stats = useAsync(() => playerApi.stats(id), [id])

  if (player.loading) return <Loading />
  if (player.error) return <ErrorState message={player.error} onRetry={player.reload} />
  const p = player.data
  const real = p.careerMatches > 0

  return (
    <section className="space-y-4">
      <div>
        <h1 className="kb-display text-2xl font-bold">{p.fullName}</h1>
        <p className="text-sm text-muted">
          {playerSubtitle(p)}{p.battingStyle && ` · ${p.battingStyle}`}{p.bowlingStyle && ` · ${p.bowlingStyle}`}
          {!real && p.country && ` · ${p.country}`}
        </p>
      </div>
      {real ? (
        <>
          <PlayerOverview player={p} />
          <AsyncBlock loading={stats.loading} error={stats.error} onRetry={stats.reload}>
            {stats.data && <CareerTables careers={stats.data.careers} note={stats.data.dataNote} />}
          </AsyncBlock>
        </>
      ) : <DemoPlayerStats id={id} stats={stats} />}
    </section>
  )
}

/** Demo players: numbers and an ML projection from the simulator's ball-by-ball matches. */
function DemoPlayerStats({ id, stats }) {
  const colors = useChartColors()
  const [position, setPosition] = useState(4)
  const projection = useAsync(() => playerApi.projection(id, position), [id, position])

  const s = stats.data
  const recent = (s?.recentBatting ?? []).map((b, i) => ({ n: i + 1, runs: b.runs, label: `Match ${b.matchId}` }))

  return (
    <>
      <AsyncBlock loading={stats.loading} error={stats.error} onRetry={stats.reload}>
        {s && (
          <>
            <Card title={`Batting · ${s.batting.innings} innings`}>
              <div className="grid grid-cols-2 gap-2 sm:grid-cols-4 lg:grid-cols-7">
                <Stat label="Runs" value={s.batting.runs} /><Stat label="Balls" value={s.batting.balls} />
                <Stat label="Average" value={s.batting.average} /><Stat label="Strike rate" value={s.batting.strikeRate} />
                <Stat label="Highest" value={s.batting.highest} /><Stat label="4s" value={s.batting.fours} /><Stat label="6s" value={s.batting.sixes} />
              </div>
              {recent.length > 1 && (
                <div className="mt-4 h-48">
                  <ResponsiveContainer>
                    <BarChart data={recent} margin={{ top: 4, right: 8, left: -16, bottom: 0 }}>
                      <CartesianGrid stroke={colors.grid} vertical={false} />
                      <XAxis dataKey="n" stroke={colors.axis} tick={{ fontSize: 11 }} />
                      <YAxis stroke={colors.axis} tick={{ fontSize: 11 }} allowDecimals={false} />
                      <Tooltip contentStyle={{ background: '#1b211e', border: '1px solid #262e2a' }} formatter={(v) => [`${v} runs`, 'Score']} labelFormatter={(n) => recent[n - 1]?.label} />
                      <Bar dataKey="runs" fill={colors.home} radius={[4, 4, 0, 0]} isAnimationActive={false} />
                    </BarChart>
                  </ResponsiveContainer>
                  <p className="text-xs text-faint">Last {recent.length} innings, oldest first</p>
                </div>
              )}
            </Card>
            <Card title={`Bowling · ${s.bowling.innings} innings`}>
              <div className="grid grid-cols-2 gap-2 sm:grid-cols-3 lg:grid-cols-6">
                <Stat label="Overs" value={oversText(s.bowling.balls)} /><Stat label="Wickets" value={s.bowling.wickets} />
                <Stat label="Runs" value={s.bowling.runs} /><Stat label="Economy" value={s.bowling.economy} />
                <Stat label="Average" value={s.bowling.average} /><Stat label="Best" value={s.bowling.best} />
              </div>
            </Card>
            <Card title="Recent innings">
              <table className="w-full text-sm">
                <thead className="text-left text-muted"><tr><th>Match</th><th className="text-right">Batting</th><th className="text-right">SR</th></tr></thead>
                <tbody>
                  {s.recentBatting.slice().reverse().map((b, i) => (
                    <tr key={i} className="border-t border-line">
                      <td className="py-1.5"><Link to={`/matches/${b.matchId}/scorecard`} className="hover:text-accent-text">#{b.matchId}</Link></td>
                      <td className="text-right">{b.runs}{b.out ? '' : '*'} ({b.balls})</td><td className="text-right">{strikeRate(b.runs, b.balls)}</td>
                    </tr>
                  ))}
                  {s.recentBowling.slice().reverse().map((b, i) => (
                    <tr key={`b${i}`} className="border-t border-line text-soft">
                      <td className="py-1.5"><Link to={`/matches/${b.matchId}/scorecard`} className="hover:text-accent-text">#{b.matchId}</Link> (bowling)</td>
                      <td className="text-right">{b.wickets}/{b.runs} ({oversText(b.balls)})</td><td className="text-right">econ {economy(b.runs, b.balls)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
              <p className="mt-2 text-xs text-faint">{s.dataNote}</p>
            </Card>
          </>
        )}
      </AsyncBlock>
      <Card title="Next-innings projection (ML)" action={
        <label className="text-xs text-muted">Batting position{' '}
          <select aria-label="Batting position" value={position} onChange={(e) => setPosition(Number(e.target.value))} className="rounded bg-raised px-1 py-0.5">
            {Array.from({ length: 11 }, (_, i) => <option key={i + 1}>{i + 1}</option>)}
          </select>
        </label>}>
        <AsyncBlock loading={projection.loading} error={projection.error}>
          {projection.data?.available ? (
            <div className="space-y-2 text-sm">
              <p>Expected runs: <span className="text-lg font-bold">{projection.data.batting.expected.toFixed(1)}</span> <span className="text-muted">(typical error ±{projection.data.batting.testMae.toFixed(1)} runs)</span></p>
              <p>Expected wickets: <span className="text-lg font-bold">{projection.data.bowling.expected.toFixed(2)}</span> <span className="text-muted">(typical error ±{projection.data.bowling.testMae.toFixed(2)})</span></p>
              <p className="text-xs text-faint">{projection.data.note}. Model {projection.data.batting.modelVersion}, trained on Cricsheet international T20s.</p>
            </div>
          ) : <p className="text-sm text-muted">{projection.data?.note}</p>}
        </AsyncBlock>
      </Card>
    </>
  )
}
