/**
 * Turns the saved score updates of a real match into innings with points over time.
 * CricketData sends a score line every few minutes, not balls, so each point is one real update and nothing
 * between two points is made up.
 */
import { oversText, oversToBalls, parsePayload, resolveSnapshotLines } from './cricket.js'

const MILESTONES = [50, 100, 150, 200, 250, 300, 350, 400, 450, 500]

const plural = (n, word) => `${n} ${word}${n === 1 ? '' : 's'}`

export const ballsText = (balls) => (balls % 6 ? oversText(balls) : String(balls / 6))

const rate = (runs, balls) => (balls > 0 ? (runs * 6) / balls : 0)

/** Team id of the side that batted first when no update shows it: toss, then result text. Same rules as the backend. */
function firstTeamId(match) {
  const home = match.homeTeam.id
  const away = match.awayTeam.id
  if (match.tossWinnerTeamId && match.tossDecision) {
    if (match.tossDecision === 'BAT') return match.tossWinnerTeamId
    return match.tossWinnerTeamId === home ? away : home
  }
  const won = /\bwon by\b.*\b(runs?|wkts?|wickets?)\b/i.exec(match.resultText ?? '')
  if (!won || !match.winnerTeamId) return null
  if (/^run/i.test(won[1])) return match.winnerTeamId
  return match.winnerTeamId === home ? away : home
}

const SHORTENED = /reduced|dls|d\/l|revised/i

/** True when overs were cut or the target was revised, so "needs X from Y balls" would be wrong. */
export function isShortened(events) {
  return events.some((e) => e.type === 'SCORE_SNAPSHOT' && SHORTENED.test(parsePayload(e).statusText ?? ''))
}

/**
 * Innings of a real match for the Scorecard, in batting order: [{ ...line, title, target }].
 * `lines` is the saved scorecard, or the latest score when no scorecard is saved. Sides stay in the order the
 * provider sent when nothing shows who batted first, and then no target is given.
 */
export function scorecardInnings(match, lines, events) {
  const resolved = resolveSnapshotLines(match, lines)
  const seen = snapshotInnings(match, events)
  const startedAt = (i) => seen[i]?.points[0].sequence
  const sawFirst = seen.length === 1 || startedAt(0) < startedAt(1)
  const first = sawFirst ? seen[0].team.id : firstTeamId(match)
  const multi = resolved.some((l) => Number(l.num) > 1)
  const sorted = [...resolved].sort((a, b) =>
    Number(a.num) - Number(b.num) || (first == null ? 0 : Number(b.team?.id === first) - Number(a.team?.id === first)))
  const limited = !multi && match.format !== 'TEST'
  const knownOrder = first != null && !isShortened(events) && !SHORTENED.test(match.resultText ?? '')
  return sorted.map((l, i) => {
    const team = l.team?.name ?? String(l.displayLabel ?? l.inning).replace(/ Inning \d+$/i, '')
    return {
      ...l,
      title: multi ? `${team} (${Number(l.num) > 1 ? '2nd' : '1st'} innings)` : team,
      target: limited && knownOrder && i === 1 ? sorted[0].runs + 1 : null,
    }
  })
}

/**
 * Innings in batting order: [{ key, number, team, points: [{ sequence, at, runs, wickets, balls,
 * addedRuns, addedWickets, addedBalls, fromBalls }] }]. Repeated scores are dropped.
 */
export function snapshotInnings(match, events) {
  const byKey = new Map()
  for (const e of events) {
    if (e.type !== 'SCORE_SNAPSHOT') continue
    const snap = parsePayload(e)
    for (const line of resolveSnapshotLines(match, snap.lines ?? [])) {
      const balls = oversToBalls(line.overs)
      if (!line.team || balls === 0) continue
      const key = `${line.team.id}-${line.num}`
      if (!byKey.has(key)) byKey.set(key, { key, num: Number(line.num), team: line.team, points: [] })
      const { points } = byKey.get(key)
      const point = { sequence: e.sequence, at: snap.capturedAt || e.occurredAt, runs: line.runs, wickets: line.wickets, balls }
      const last = points[points.length - 1]
      if (last && balls < last.balls) continue
      if (last && balls === last.balls) {
        // same ball count: either a repeat or a corrected score
        if (last.runs !== line.runs || last.wickets !== line.wickets) points[points.length - 1] = { ...last, runs: line.runs, wickets: line.wickets }
        continue
      }
      points.push(point)
    }
  }
  const first = firstTeamId(match)
  const innings = [...byKey.values()].sort((a, b) =>
    a.num - b.num
    || a.points[0].sequence - b.points[0].sequence
    || Number(b.team.id === first) - Number(a.team.id === first))
  innings.forEach((inn, i) => {
    inn.number = i + 1
    inn.points = inn.points.map((p, j) => {
      const prev = inn.points[j - 1] ?? { runs: 0, wickets: 0, balls: 0 }
      return {
        ...p,
        fromBalls: prev.balls,
        addedRuns: Math.max(0, p.runs - prev.runs),
        addedWickets: Math.max(0, p.wickets - prev.wickets),
        addedBalls: p.balls - prev.balls,
      }
    })
  })
  return innings
}

/** True when there is a story over time to draw, not just final totals. */
export const hasProgress = (innings) => innings.some((inn) => inn.points.length >= 2)

/** First update of an innings came well after it began, so what was added since then is unknown. */
const isLateStart = (p) => p.fromBalls === 0 && p.balls > 30

/** Factual sentence(s) for one update, built only from the saved score lines. */
function describe(match, innings, inn, point, shortened) {
  const multi = innings.some((i) => i.num > 1)
  const headline = `${inn.team.name}${multi ? ` (${inn.num === 1 ? '1st' : '2nd'} innings)` : ''} ${point.runs}/${point.wickets} after ${ballsText(point.balls)} overs`
  const details = []
  if (point.fromBalls > 0) {
    const wickets = point.addedWickets ? ` and ${plural(point.addedWickets, 'wicket')}` : ', no wicket'
    details.push(`${plural(point.addedRuns, 'run')}${wickets} in the last ${ballsText(point.addedBalls)} overs.`)
  }
  if (isLateStart(point)) return { headline, details: `Run rate ${rate(point.runs, point.balls).toFixed(2)}.` }
  const passed = MILESTONES.filter((m) => point.runs - point.addedRuns < m && point.runs >= m).pop()
  if (passed) details.push(`${passed} up.`)
  if (!multi && inn.number === 2 && match.oversPerInnings) {
    const target = innings[0].points[innings[0].points.length - 1].runs + 1
    const left = match.oversPerInnings * 6 - point.balls
    const need = target - point.runs
    if (need > 0 && left > 0 && point.wickets < 10 && !shortened) {
      details.push(`Need ${need} from ${plural(left, 'ball')} (${rate(need, left).toFixed(2)} an over).`)
    }
  }
  return { headline, details: details.join(' ') }
}

/** Commentary feed, newest first. */
export function snapshotFeed(match, events) {
  const innings = snapshotInnings(match, events)
  const shortened = isShortened(events)
  return innings.flatMap((inn) => inn.points.map((p, i) => ({
    key: `${inn.key}-${p.sequence}`,
    at: isLateStart(p) ? null : p.at,
    over: ballsText(p.balls),
    chip: isLateStart(p) ? null : p.addedWickets ? (p.addedWickets > 1 ? `W×${p.addedWickets}` : 'W') : `+${p.addedRuns}`,
    ...describe(match, innings, inn, p, shortened),
    inningsEnd: i === inn.points.length - 1 && inn.number < innings.length
      ? `End of innings ${inn.number} · ${inn.team.name} ${p.runs}/${p.wickets} (${ballsText(p.balls)} ov)` : null,
  }))).reverse()
}

/** Highest and lowest scoring stretch of an innings, or null with fewer than three updates. */
export function inningsStretches(inn) {
  if (inn.points.length < 3) return null
  const ranked = [...inn.points].sort((a, b) => rate(b.addedRuns, b.addedBalls) - rate(a.addedRuns, a.addedBalls))
  const text = (p) => `${plural(p.addedRuns, 'run')}${p.addedWickets ? `, ${plural(p.addedWickets, 'wicket')}` : ''} in overs ${ballsText(p.fromBalls)}–${ballsText(p.balls)}`
  return { fastest: text(ranked[0]), slowest: text(ranked[ranked.length - 1]) }
}

/** Worm rows on a numeric overs axis; every innings starts at 0. */
export function wormRows(innings) {
  const rows = new Map([[0, { over: 0, ...Object.fromEntries(innings.map((i) => [i.key, 0])) }]])
  for (const inn of innings) {
    for (const p of inn.points) rows.set(p.balls, { ...(rows.get(p.balls) ?? { over: p.balls / 6 }), [inn.key]: p.runs, [`${inn.key}_wkts`]: p.wickets })
  }
  return [...rows.values()].sort((a, b) => a.over - b.over)
}

/** Average runs per over between one update and the next. */
export function rateRows(inn) {
  const rows = inn.points.map((p) => ({
    over: p.balls / 6,
    rate: Number(rate(p.addedRuns, p.addedBalls).toFixed(2)),
    label: `Overs ${ballsText(p.fromBalls)}–${ballsText(p.balls)}: ${plural(p.addedRuns, 'run')}${p.addedWickets ? `, ${plural(p.addedWickets, 'wicket')}` : ''}`,
  }))
  return rows.length ? [{ ...rows[0], over: 0 }, ...rows] : []
}
