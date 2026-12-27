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

function parseInningLabel(label) {
  const m = String(label || '').trim().match(/^(.*?)\s+Innings?\s*(\d+)?$/i)
  if (m) return { prefix: m[1].trim(), num: m[2] || '1' }
  return { prefix: String(label || '').trim(), num: '1' }
}

/**
 * Matches CricketData score lines to homeTeam / awayTeam, properly handling the provider quirk
 * where the second innings is labelled "TeamA,TeamB Inning 1" (e.g. "Uttar Pradesh,Assam Inning 1").
 * Returns an array of { ...line, teamId, displayLabel }.
 */
export function resolveSnapshotLines(match, rawLines) {
  if (!rawLines?.length) return []
  const home = match?.homeTeam
  const away = match?.awayTeam
  const homeName = home?.name?.trim().toLowerCase() || ''
  const awayName = away?.name?.trim().toLowerCase() || ''

  const matchSingleTeam = (prefix) => {
    const p = prefix.trim().toLowerCase()
    if (!p) return null
    if (homeName && p === homeName) return home
    if (awayName && p === awayName) return away
    if (homeName && p.startsWith(homeName) && !(awayName && p.startsWith(awayName))) return home
    if (awayName && p.startsWith(awayName)) return away
    return null
  }

  // First pass: direct single-team labels (no comma) and explicit teamId lines
  const resolved = rawLines.map((l) => {
    const { prefix, num } = parseInningLabel(l.label ?? l.inning)
    if (l.teamId != null) {
      const t = l.teamId === home?.id ? home : l.teamId === away?.id ? away : null
      return { ...l, num, hasComma: false, team: t, displayLabel: t ? `${t.name} Inning ${num}` : (l.label ?? l.inning) }
    }
    const hasComma = prefix.includes(',')
    const team = hasComma ? null : matchSingleTeam(prefix)
    return {
      ...l,
      num,
      hasComma,
      team,
      displayLabel: team ? `${team.name} Inning ${num}` : (l.label ?? l.inning),
    }
  })

  // Track which team already owns each innings number from unambiguous single-team lines
  const takenByInning = new Map()
  for (const r of resolved) {
    if (r.team) {
      if (!takenByInning.has(r.num)) takenByInning.set(r.num, new Set())
      takenByInning.get(r.num).add(r.team.id)
    }
  }

  // Second pass: assign combined "TeamA,TeamB Inning N" labels to the team NOT already taken in Inning N
  return resolved.map((r) => {
    if (r.team || !r.hasComma) return r
    const taken = takenByInning.get(r.num) ?? new Set()
    let team = null
    if (home && away) {
      if (taken.has(home.id) && !taken.has(away.id)) team = away
      else if (taken.has(away.id) && !taken.has(home.id)) team = home
      else team = home
    } else {
      team = home || away || null
    }
    return {
      ...r,
      team,
      teamId: team?.id ?? r.teamId ?? null,
      displayLabel: team ? `${team.name} Inning ${r.num}` : r.displayLabel,
    }
  })
}

/**
 * Matches score lines (from either state.innings, state.snapshot.lines, or match.scores)
 * to a specific team object. Handles CricketData labels like "Delhi Inning 1" and
 * combined quirks like "Uttar Pradesh,Assam Inning 1".
 */
export function scoresForTeam(match, state, team) {
  if (!team) return []
  const innings = state?.innings ?? []
  if (innings.length > 0) {
    return innings
      .filter((i) => i.battingTeamId === team.id)
      .map((i) => ({ label: `Innings ${i.number}`, runs: i.runs, wickets: i.wickets, overs: oversText(i.legalBalls) }))
  }
  const snapLines = state?.snapshot?.lines ?? []
  const matchScores = match?.scores ?? []
  const raw = snapLines.length > 0
    ? snapLines.map((l) => ({ label: l.inning, teamId: null, runs: l.runs, wickets: l.wickets, overs: l.overs }))
    : matchScores

  return resolveSnapshotLines(match, raw).filter((r) => r.team?.id === team.id || r.teamId === team.id)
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
  if (diff < -3 * 60 * 60 * 1000) return '' // long past: the feed has not told us what happened
  if (diff <= 0) return 'Starting soon'
  const totalMins = Math.floor(diff / 60000)
  const days = Math.floor(totalMins / (60 * 24))
  const hours = Math.floor((totalMins % (60 * 24)) / 60)
  const mins = totalMins % 60
  if (days > 0) return `Starts in ${days}d ${hours}h`
  if (hours > 0) return `Starts in ${hours}h ${mins}m`
  return `Starts in ${mins}m`
}

const STATUS_LABELS = {
  SCHEDULED: 'Upcoming', LIVE: 'Live', PAUSED: 'Paused', INNINGS_BREAK: 'Innings break', COMPLETED: 'Completed', ABANDONED: 'Abandoned',
}

export const statusLabel = (status) => STATUS_LABELS[status] ?? titleCase(status)

/** True for a finished match without a winner because of rain or similar; a tie is a result. */
export const isNoResult = (match) =>
  match?.status === 'COMPLETED' && /no result|abandon|cancel|called off/i.test(match.resultText || match.statusText || '')

/**
 * The line under the score. The feed's "Match starts at Dec 29, 14:00 GMT" is dropped, because the page already
 * shows the start in the fan's own time.
 */
export function statusLine(match, state) {
  const text = match.resultText || state?.snapshot?.statusText || match.statusText || ''
  return match.status === 'SCHEDULED' && /^match (starts|not started)/i.test(text) ? '' : text
}

export const SCORE_DELAY_MS = 20 * 60 * 1000

const MAX_LIVE_MS = {
  T20: 6 * 60 * 60 * 1000,
  ODI: 11 * 60 * 60 * 1000,
  TEST: 6 * 24 * 60 * 60 * 1000,
}

const IN_PLAY = ['LIVE', 'PAUSED', 'INNINGS_BREAK']

/** True when a real match should be over by now, but the feed has sent no result. */
export function isResultAwaited(match, nowMs = Date.now()) {
  if (match?.source !== 'CRICKETDATA') return false
  if (match.status !== 'SCHEDULED' && !IN_PLAY.includes(match.status)) return false
  if (!match?.scheduledStart) return false
  const start = new Date(match.scheduledStart).getTime()
  if (Number.isNaN(start)) return false
  const maxMs = MAX_LIVE_MS[match.format] ?? MAX_LIVE_MS.T20
  return nowMs - start > maxMs
}

/** True when a CricketData LIVE Test is outside its daily play window ([start-30m, start+9h] UTC). */
export function isTestAtStumps(match, nowMs = Date.now()) {
  if (match?.source !== 'CRICKETDATA' || match?.format !== 'TEST') return false
  if (match?.status !== 'LIVE' && match?.status !== 'PAUSED' && match?.status !== 'INNINGS_BREAK') return false
  if (!match?.scheduledStart || isResultAwaited(match, nowMs)) return false
  const start = new Date(match.scheduledStart)
  const now = new Date(nowMs)
  if (Number.isNaN(start.getTime()) || Number.isNaN(now.getTime())) return false
  const startSec = start.getUTCHours() * 3600 + start.getUTCMinutes() * 60 + start.getUTCSeconds()
  const nowSec = now.getUTCHours() * 3600 + now.getUTCMinutes() * 60 + now.getUTCSeconds()
  const diffSec = ((nowSec - startSec) % 86400 + 86400) % 86400
  const inPlay = diffSec <= 9 * 3600 || diffSec >= 86400 - 30 * 60
  return !inPlay
}

/** Returns the last checked/updated timestamp (ISO string or null) for a match. */
export function lastUpdatedIso(match, state) {
  const candidates = [state?.lastCheckedAt, state?.snapshot?.capturedAt, match?.lastUpdatedAt]
    .filter(Boolean)
    .map((iso) => ({ iso, t: new Date(iso).getTime() }))
    .filter((x) => !Number.isNaN(x.t))
  if (!candidates.length) return null
  candidates.sort((a, b) => b.t - a.t)
  return candidates[0].iso
}

/** True when a real CricketData LIVE match's score check is missing or older than the backend threshold (min 20m). */
export function isScoreDelayed(match, state, nowMs = Date.now()) {
  if (match?.source !== 'CRICKETDATA' || match?.status !== 'LIVE') return false
  if (isResultAwaited(match, nowMs) || isTestAtStumps(match, nowMs)) return false
  const iso = lastUpdatedIso(match, state)
  if (!iso) return true
  const t = new Date(iso).getTime()
  if (Number.isNaN(t)) return true
  const thresholdMs = match?.scoreDelayThresholdMs > SCORE_DELAY_MS ? match.scoreDelayThresholdMs : SCORE_DELAY_MS
  return nowMs - t > thresholdMs
}
