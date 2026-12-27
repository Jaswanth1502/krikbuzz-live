import { Pill } from './ui.jsx'
import { isNoResult, isResultAwaited, isScoreDelayed, isTestAtStumps, statusLabel } from '../utils/cricket.js'

/** One status badge for a match, the same on every page. */
export function MatchStatus({ match, state = null }) {
  if (isResultAwaited(match)) return <Pill tone="warn">Result awaited</Pill>
  if (match.status === 'LIVE') {
    if (isTestAtStumps(match)) return <Pill>Stumps</Pill>
    if (isScoreDelayed(match, state)) return <Pill tone="warn">Score delayed</Pill>
    return <Pill tone="live"><span className="h-1.5 w-1.5 animate-pulse rounded-full bg-on-live" />LIVE</Pill>
  }
  if (isNoResult(match)) return <Pill>No result</Pill>
  if (match.status === 'COMPLETED') return <Pill tone="accent">Result</Pill>
  return <Pill>{statusLabel(match.status)}</Pill>
}

/** Every match shows where its data comes from, so a simulation is never mistaken for a real fixture. */
export function SourcePill({ source, short = false }) {
  return source === 'SIMULATED' ? <Pill tone="sim">Simulated</Pill> : <Pill tone="real">{short ? 'Real' : 'Real · CricketData'}</Pill>
}
