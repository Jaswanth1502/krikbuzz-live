import { hasProgress, inningsStretches, rateRows, snapshotFeed, snapshotInnings, wormRows } from './snapshots.js'

const match = { homeTeam: { id: 1, name: 'India', shortName: 'IND' }, awayTeam: { id: 2, name: 'Sri Lanka', shortName: 'SL' }, oversPerInnings: 20 }
const snap = (sequence, lines, statusText = 'Live') => ({
  sequence, type: 'SCORE_SNAPSHOT',
  payload: JSON.stringify({ statusText, capturedAt: '2026-12-27T14:00:00Z', lines: lines.map(([inning, runs, wickets, overs]) => ({ inning, runs, wickets, overs })) }),
})
const SL = 'Sri Lanka Inning 1'
const IND = 'India Inning 1'
const events = [
  snap(1, [], 'Match not started'),
  snap(2, [[SL, 14, 0, '2']]),
  snap(3, [[SL, 14, 0, '2']], 'Drinks'),
  snap(4, [[SL, 60, 3, '8.3']]),
  snap(5, [[SL, 164, 7, '20']]),
  snap(6, [[IND, 52, 1, '6'], [SL, 164, 7, '20']]),
]

describe('snapshotInnings', () => {
  it('orders innings by who scored first, not by provider line order, and drops repeats', () => {
    const inns = snapshotInnings(match, events)
    expect(inns.map((i) => i.team.shortName)).toEqual(['SL', 'IND'])
    expect(inns[0].points.map((p) => p.sequence)).toEqual([2, 4, 5])
    expect(inns[0].points[1]).toMatchObject({ addedRuns: 46, addedWickets: 3, addedBalls: 39, fromBalls: 12 })
    expect(hasProgress(inns)).toBe(true)
  })

  it('applies a corrected score at the same ball and ignores one that goes backwards', () => {
    const [inn] = snapshotInnings(match, [snap(1, [[SL, 14, 0, '2']]), snap(2, [[SL, 15, 0, '2']]), snap(3, [[SL, 9, 0, '1.4']])])
    expect(inn.points).toHaveLength(1)
    expect(inn.points[0].runs).toBe(15)
  })

  it('uses the result when a match was first seen after it ended', () => {
    const done = { ...match, winnerTeamId: 1, resultText: 'India won by 7 wkts' }
    const inns = snapshotInnings(done, [snap(1, [[IND, 165, 3, '18'], [SL, 164, 7, '20']])])
    expect(inns.map((i) => i.team.shortName)).toEqual(['SL', 'IND'])
    expect(hasProgress(inns)).toBe(false)
  })
})

describe('charts and feed', () => {
  it('starts the worm at zero and averages the rate between updates', () => {
    const inns = snapshotInnings(match, events)
    expect(wormRows(inns)[0]).toEqual({ over: 0, '2-1': 0, '1-1': 0 })
    expect(rateRows(inns[0]).map((r) => r.rate)).toEqual([7, 7, 7.08, 9.04])
    expect(inningsStretches(inns[0])).toEqual({ fastest: '104 runs, 4 wickets in overs 8.3–20', slowest: '14 runs in overs 0–2' })
  })

  it('writes newest first with the chase equation and the innings break', () => {
    const feed = snapshotFeed(match, events)
    expect(feed[0]).toMatchObject({ headline: 'India 52/1 after 6 overs' })
    expect(feed[1].inningsEnd).toBe('End of innings 1 · Sri Lanka 164/7 (20 ov)')
    const next = snapshotFeed(match, [...events, snap(7, [[SL, 164, 7, '20'], [IND, 66, 3, '8.2']])])
    expect(next[0]).toMatchObject({ chip: 'W×2', details: '14 runs and 2 wickets in the last 2.2 overs. Need 99 from 70 balls (8.49 an over).' })
  })

  it('gives no chase equation once overs are reduced', () => {
    const feed = snapshotFeed(match, [...events, snap(7, [[SL, 164, 7, '20'], [IND, 66, 3, '8.2']], 'Match reduced to 15 overs')])
    expect(feed[0].details).not.toContain('Need')
  })
})
