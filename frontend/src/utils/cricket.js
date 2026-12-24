/** Small cricket formatting helpers shared by the match pages. */

export const oversText = (legalBalls) => `${Math.floor(legalBalls / 6)}.${legalBalls % 6}`

export const runRate = (runs, legalBalls) => (legalBalls ? ((runs * 6) / legalBalls).toFixed(2) : '0.00')

export const strikeRate = (runs, balls) => (balls ? ((runs * 100) / balls).toFixed(1) : '–')

export const economy = (runs, legalBalls) => (legalBalls ? ((runs * 6) / legalBalls).toFixed(2) : '–')

export const titleCase = (s) => (s ? s.toLowerCase().replace(/_/g, ' ').replace(/\b\w/g, (c) => c.toUpperCase()) : '')

export function parsePayload(event) {
  if (!event?.payload) return {}
  if (typeof event.payload === 'object') return event.payload
  try {
    return JSON.parse(event.payload)
  } catch {
    return {}
  }
}

/** Short label for a ball chip: "W", "4", "6", "1wd", "nb+2", "•". */
export function ballLabel(d) {
  if (d.wicketType) return 'W'
  const x = d.extrasType
  if (x === 'WIDE') return d.extraRuns > 1 ? `${d.extraRuns}wd` : 'wd'
  if (x === 'NO_BALL') return d.batRuns ? `nb+${d.batRuns}` : 'nb'
  if (x === 'BYE') return `${d.extraRuns}b`
  if (x === 'LEG_BYE') return `${d.extraRuns}lb`
  return d.batRuns === 0 ? '•' : String(d.batRuns)
}

export function ballTone(label) {
  if (label.startsWith('W')) return 'bg-live text-on-live'
  if (/^4/.test(label) && !/[a-z]/.test(label.replace('(fh)', ''))) return 'bg-info text-on-info'
  if (/^6/.test(label) && !/[a-z]/.test(label.replace('(fh)', ''))) return 'bg-six text-on-six'
  if (/wd|nb|lb|\db/.test(label)) return 'bg-warn/20 text-warn ring-1 ring-warn/50'
  return 'bg-raised-2 text-soft'
}

/** Runs a delivery adds to the batting side's total. */
export const deliveryRuns = (d) => (d.batRuns || 0) + (d.extraRuns || 0)

/** Walk the event log and attach over/ball numbers and the running score to each delivery. */
export function deliveriesFromEvents(events) {
  const out = []
  let innings = 0
  let legal = 0
  let runs = 0
  let wickets = 0
  for (const e of events) {
    const p = parsePayload(e)
    if (e.type === 'INNINGS_STARTED' || p.kind === 'INNINGS_STARTED') {
      innings += 1
      legal = 0
      runs = 0
      wickets = 0
      continue
    }
    if (e.type !== 'DELIVERY') continue
    if (innings === 0) innings = 1
    const isLegal = p.extrasType !== 'WIDE' && p.extrasType !== 'NO_BALL'
    const over = Math.floor(legal / 6)
    const ball = (legal % 6) + 1
    if (isLegal) legal += 1
    runs += deliveryRuns(p)
    if (p.wicketType) wickets += 1
    out.push({ sequence: e.sequence, innings, over, ball, legal: isLegal, ...p, total: runs, wickets, legalBalls: legal })
  }
  return out
}

export const SOURCE_LABEL = { SIMULATED: 'Simulated', CRICKETDATA: 'CricketData' }
