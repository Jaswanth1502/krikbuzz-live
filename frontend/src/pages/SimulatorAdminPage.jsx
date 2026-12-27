import { useState } from 'react'
import { Link } from 'react-router-dom'
import { Pause, Play, SkipForward, Users } from 'lucide-react'
import { AsyncBlock, Button, Card, ErrorState, Field, inputClass } from '../components/ui.jsx'
import { MatchStatus } from '../components/MatchBadges.jsx'
import useAsync from '../hooks/useAsync.js'
import useVisibleInterval from '../hooks/useVisibleInterval.js'
import { matchApi, simulatorApi, teamsApi } from '../services/api.js'
import { errorMessage } from '../services/apiClient.js'

const EMPTY = { homeTeamId: '', awayTeamId: '', format: 'T20', oversPerInnings: '', venue: '', seed: '', ballIntervalMs: 3000 }

export default function SimulatorAdminPage() {
  const teams = useAsync(() => teamsApi.list({ size: 200, sort: 'name' }), [])
  const sims = useAsync(() => matchApi.list({ source: 'SIMULATED', size: 20, sort: 'id,desc' }), [])
  useVisibleInterval(sims.refresh, 10_000) // matches finish on their own
  const [form, setForm] = useState(EMPTY)
  const [msg, setMsg] = useState(null)
  const [busy, setBusy] = useState(false)
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value })

  const act = async (fn, okText) => {
    setBusy(true)
    setMsg(null)
    try {
      const r = await fn()
      setMsg({ ok: true, text: typeof okText === 'function' ? okText(r) : okText })
      sims.refresh()
      return r
    } catch (e) {
      setMsg({ ok: false, text: errorMessage(e) })
      return null
    } finally {
      setBusy(false)
    }
  }

  const demoTeams = () => act(simulatorApi.demoTeams, 'Created two demo teams with full squads.').then((r) => {
    if (r) {
      teams.reload()
      setForm((f) => ({ ...f, homeTeamId: String(r.homeTeamId), awayTeamId: String(r.awayTeamId) }))
    }
  })

  const create = (e) => {
    e.preventDefault()
    const body = {
      homeTeamId: Number(form.homeTeamId), awayTeamId: Number(form.awayTeamId), format: form.format,
      oversPerInnings: form.format === 'CUSTOM' ? Number(form.oversPerInnings) : undefined,
      venue: form.venue.trim() || undefined, seed: form.seed ? Number(form.seed) : undefined,
      ballIntervalMs: Number(form.ballIntervalMs),
    }
    act(() => simulatorApi.create(body), (m) => `Created simulated match #${m.id}. Start it below.`)
  }

  return (
    <section className="space-y-4">
      <h1 className="kb-display text-2xl font-bold">Demo simulator</h1>
      <p className="text-sm text-muted">Simulated matches use the same event pipeline as real ones and are always labelled “Simulated”. Teams need at least 11 players; demo teams come with full squads.</p>
      {msg && (msg.ok ? <p className="text-sm text-accent-text">{msg.text}</p> : <ErrorState message={msg.text} />)}
      <Card title="New simulated match" action={<Button variant="ghost" onClick={demoTeams} disabled={busy}><Users className="h-4 w-4" />Create demo teams</Button>}>
        <AsyncBlock loading={teams.loading} error={teams.error} onRetry={teams.reload}>
          <form onSubmit={create} className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
            <Field label="Home team">
              <select className={inputClass} value={form.homeTeamId} onChange={set('homeTeamId')} required>
                <option value="" disabled>Choose</option>
                {teams.data?.content?.map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}
              </select>
            </Field>
            <Field label="Away team">
              <select className={inputClass} value={form.awayTeamId} onChange={set('awayTeamId')} required>
                <option value="" disabled>Choose</option>
                {teams.data?.content?.filter((t) => String(t.id) !== form.homeTeamId).map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}
              </select>
            </Field>
            <Field label="Format">
              <select className={inputClass} value={form.format} onChange={set('format')}>
                <option value="T20">T20 (20 overs)</option><option value="ODI">ODI (50 overs)</option><option value="CUSTOM">Custom</option>
              </select>
            </Field>
            {form.format === 'CUSTOM' && (
              <Field label="Overs per innings"><input type="number" min={1} max={50} className={inputClass} value={form.oversPerInnings} onChange={set('oversPerInnings')} required /></Field>
            )}
            <Field label="Venue (optional)"><input className={inputClass} value={form.venue} maxLength={200} onChange={set('venue')} /></Field>
            <Field label="Seed (optional)" hint="Same seed, same match"><input type="number" className={inputClass} value={form.seed} onChange={set('seed')} /></Field>
            <Field label="Ball interval (ms)"><input type="number" min={50} max={60000} className={inputClass} value={form.ballIntervalMs} onChange={set('ballIntervalMs')} required /></Field>
            <div className="flex items-end"><Button type="submit" disabled={busy}>Create match</Button></div>
          </form>
        </AsyncBlock>
      </Card>
      <Card title="Simulated matches">
        <AsyncBlock loading={sims.loading} error={sims.error} onRetry={sims.reload} empty={!sims.data?.content?.length} emptyText="No simulated matches yet.">
          <ul className="divide-y divide-line">
            {sims.data?.content?.map((m) => (
              <li key={m.id} className="flex flex-wrap items-center gap-3 py-2 text-sm">
                <Link to={`/matches/${m.id}/live`} className="min-w-0 flex-1 hover:text-accent-text">
                  #{m.id} {m.homeTeam.shortName} v {m.awayTeam.shortName} · {m.format}{m.oversPerInnings ? ` ${m.oversPerInnings} ov` : ''}
                  {m.resultText && <span className="text-muted"> · {m.resultText}</span>}
                </Link>
                <MatchStatus match={m} />
                {m.status === 'SCHEDULED' && <Button variant="ghost" disabled={busy} onClick={() => act(() => simulatorApi.start(m.id), `Match #${m.id} started.`)}><Play className="h-4 w-4" />Start</Button>}
                {m.status === 'LIVE' && <Button variant="ghost" disabled={busy} onClick={() => act(() => simulatorApi.pause(m.id), `Match #${m.id} paused.`)}><Pause className="h-4 w-4" />Pause</Button>}
                {m.status === 'PAUSED' && <Button variant="ghost" disabled={busy} onClick={() => act(() => simulatorApi.resume(m.id), `Match #${m.id} resumed.`)}><Play className="h-4 w-4" />Resume</Button>}
                {(m.status === 'LIVE' || m.status === 'PAUSED') && (
                  <Button variant="ghost" disabled={busy} onClick={() => act(() => simulatorApi.step(m.id, 6), (r) => `Applied ${r.applied} events (now at ${r.lastSequence}).`)}><SkipForward className="h-4 w-4" />Step 6</Button>
                )}
              </li>
            ))}
          </ul>
        </AsyncBlock>
      </Card>
    </section>
  )
}
