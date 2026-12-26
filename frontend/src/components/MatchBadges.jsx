import { Pill } from './ui.jsx'

export function StatusPill({ status, delayed = false, resultAwaited = false, stumps = false }) {
  if (status === 'LIVE' && resultAwaited) return <Pill tone="warn">Result awaited</Pill>
  if (status === 'LIVE' && stumps) return <Pill>Stumps</Pill>
  if (status === 'LIVE' && delayed) return <Pill tone="warn">Score delayed</Pill>
  if (status === 'LIVE') return <Pill tone="live"><span className="h-1.5 w-1.5 animate-pulse rounded-full bg-on-live" />LIVE</Pill>
  if (status === 'COMPLETED') return <Pill tone="good">Result</Pill>
  return <Pill>{status?.replace('_', ' ')}</Pill>
}

/** Every match shows where its data comes from, so a simulation is never mistaken for a real fixture. */
export function SourcePill({ source }) {
  return source === 'SIMULATED' ? <Pill tone="sim">Simulated</Pill> : <Pill tone="real">Real · CricketData</Pill>
}
