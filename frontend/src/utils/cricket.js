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

/** Convert cricket overs string ("48.5" or "50") to legal balls. */
export function oversToBalls(overs) {
  if (overs == null || overs === '') return 0
  const [wholeStr, ballStr] = String(overs).trim().split('.')
  const whole = Number.parseInt(wholeStr, 10)
  const balls = ballStr ? Number.parseInt(ballStr, 10) : 0
  if (Number.isNaN(whole) || Number.isNaN(balls)) return 0
  return whole * 6 + balls
}

export const snapshotRunRate = (runs, overs) => {
  const balls = oversToBalls(overs)
  return balls > 0 ? ((runs * 6) / balls).toFixed(2) : '–'
}

/**
 * Matches score lines (from either state.innings, state.snapshot.lines, or match.scores)
 * to a specific team object. Handles CricketData labels like "Delhi Inning 1" or "Mumbai Inning 2".
 */
export function scoresForTeam(match, state, team) {
  if (!team) return []
  const innings = state?.innings ?? []
  if (innings.length > 0) {
    return innings
      .filter((i) => i.battingTeamId === team.id)
      .map((i) => ({ label: `Innings ${i.number}`, runs: i.runs, wickets: i.wickets, overs: oversText(i.legalBalls) }))
  }
  const teamNameLower = team.name?.trim().toLowerCase()
  const other = match?.homeTeam?.id === team.id ? match?.awayTeam : match?.homeTeam
  const otherLower = other?.name?.trim().toLowerCase()

  const snapLines = state?.snapshot?.lines ?? []
  const matchScores = match?.scores ?? []
  const raw = snapLines.length > 0
    ? snapLines.map((l) => ({ label: l.inning, teamId: null, runs: l.runs, wickets: l.wickets, overs: l.overs }))
    : matchScores

  return raw.filter((l) => {
    if (l.teamId != null) return l.teamId === team.id
    const lbl = (l.label || '').toLowerCase()
    if (!lbl || !teamNameLower) return false
    if (lbl.startsWith(teamNameLower + ' ') || lbl === teamNameLower) return true
    if (otherLower && lbl.startsWith(otherLower + ' ')) return false
    return lbl.includes(teamNameLower)
  })
}

export function formatScoreLines(lines) {
  if (!lines?.length) return null
  const primary = lines.map((l) => `${l.runs}/${l.wickets}`).join(' & ')
  const last = lines[lines.length - 1]
  const overs = last.overs ? `${last.overs} ov` : ''
  return { primary, overs }
}

export function formatMatchDateTime(iso) {
  if (!iso) return ''
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return ''
  return d.toLocaleString(undefined, {
    weekday: 'short',
    day: 'numeric',
    month: 'short',
    year: 'numeric',
    hour: 'numeric',
    minute: '2-digit',
  })
}

export function formatGmtTime(iso) {
  if (!iso) return ''
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return ''
  return `${d.toISOString().slice(11, 16)} GMT`
}

export function countdownText(iso) {
  if (!iso) return ''
  const diff = new Date(iso).getTime() - Date.now()
  if (Number.isNaN(diff)) return ''
  if (diff <= 0) return 'Starting soon'
  const totalMins = Math.floor(diff / 60000)
  const days = Math.floor(totalMins / (60 * 24))
  const hours = Math.floor((totalMins % (60 * 24)) / 60)
  const mins = totalMins % 60
  if (days > 0) return `Starts in ${days}d ${hours}h`
  if (hours > 0) return `Starts in ${hours}h ${mins}m`
  return `Starts in ${mins}m`
}
