import { ballLabel, ballTone, deliveriesFromEvents, isResultAwaited, isScoreDelayed, isTestAtStumps, lastUpdatedIso, oversText, scoresForTeam } from './cricket.js'
import { events } from '../test/fixtures.js'

describe('cricket utils', () => {
  it('formats overs from legal balls', () => {
    expect(oversText(0)).toBe('0.0')
    expect(oversText(13)).toBe('2.1')
  })

  it('labels balls', () => {
    expect(ballLabel({ batRuns: 0 })).toBe('•')
    expect(ballLabel({ batRuns: 6 })).toBe('6')
    expect(ballLabel({ extrasType: 'WIDE', extraRuns: 1 })).toBe('wd')
    expect(ballLabel({ extrasType: 'NO_BALL', extraRuns: 1, batRuns: 4 })).toBe('nb+4')
    expect(ballLabel({ batRuns: 0, wicketType: 'BOWLED' })).toBe('W')
  })

  it('colours engine labels by what happened', () => {
    expect(ballTone('W+1')).toContain('bg-live')
    expect(ballTone('4')).toContain('bg-info')
    expect(ballTone('6')).toContain('bg-six')
    expect(ballTone('4lb')).toContain('warn')
    expect(ballTone('1wd')).toContain('warn')
    expect(ballTone('0')).toContain('bg-raised-2')
  })

  it('numbers deliveries: a wide does not use up a ball', () => {
    const balls = deliveriesFromEvents(events)
    expect(balls.map((b) => `${b.over}.${b.ball}`)).toEqual(['0.1', '0.2', '0.2', '0.3', '0.4'])
    expect(balls.map((b) => b.total)).toEqual([4, 5, 5, 5, 9])
    expect(balls.at(-1).wickets).toBe(1)
    expect(balls.at(-1).legalBalls).toBe(4)
  })

  it('assigns combined CricketData inning labels to the right team', () => {
    const home = { id: 1, name: 'Uttar Pradesh' }
    const away = { id: 2, name: 'Assam' }
    const match = {
      homeTeam: home,
      awayTeam: away,
      scores: [
        { label: 'uttar pradesh Inning 1', teamId: null, runs: 326, wickets: 8, overs: '50' },
        { label: 'Uttar Pradesh,Assam Inning 1', teamId: null, runs: 274, wickets: 10, overs: '45.3' },
      ],
    }
    expect(scoresForTeam(match, null, home).map((s) => `${s.runs}/${s.wickets}`)).toEqual(['326/8'])
    expect(scoresForTeam(match, null, away).map((s) => `${s.runs}/${s.wickets}`)).toEqual(['274/10'])

    const rcb = { id: 48, name: 'Real Challengers Bengaluru' }
    const jv = { id: 49, name: 'Jharkhand Vanguard' }
    const match2 = {
      homeTeam: rcb,
      awayTeam: jv,
      scores: [
        { label: 'jharkhand vanguard Inning 1', teamId: null, runs: 72, wickets: 8, overs: '9' },
        { label: 'Real Challengers Bengaluru,Jharkhand Vanguard Inning 1', teamId: null, runs: 73, wickets: 1, overs: '7.4' },
      ],
    }
    expect(scoresForTeam(match2, null, rcb).map((s) => `${s.runs}/${s.wickets}`)).toEqual(['73/1'])
    expect(scoresForTeam(match2, null, jv).map((s) => `${s.runs}/${s.wickets}`)).toEqual(['72/8'])
  })

  it('flags live CricketData scores older than 20 minutes as delayed', () => {
    const now = Date.parse('2026-12-26T12:00:00Z')
    const fresh = { source: 'CRICKETDATA', status: 'LIVE', lastUpdatedAt: '2026-12-26T11:45:00Z' }
    const stale = { source: 'CRICKETDATA', status: 'LIVE', lastUpdatedAt: '2026-12-26T11:39:00Z' }
    const missing = { source: 'CRICKETDATA', status: 'LIVE', lastUpdatedAt: null }
    const sim = { source: 'SIMULATED', status: 'LIVE', lastUpdatedAt: '2026-12-26T10:00:00Z' }
    const done = { source: 'CRICKETDATA', status: 'COMPLETED', lastUpdatedAt: '2026-12-26T10:00:00Z' }

    expect(isScoreDelayed(fresh, null, now)).toBe(false)
    expect(isScoreDelayed(stale, null, now)).toBe(true)
    expect(isScoreDelayed(missing, null, now)).toBe(true)
    expect(isScoreDelayed(sim, null, now)).toBe(false)
    expect(isScoreDelayed(done, null, now)).toBe(false)
  })

  it('uses backend scoreDelayThresholdMs and detects stale LIVE matches as result awaited', () => {
    const now = Date.parse('2026-12-26T18:00:00Z')
    // 30m old with 40m backend threshold -> NOT delayed
    const throttledOk = {
      source: 'CRICKETDATA',
      format: 'T20',
      status: 'LIVE',
      scheduledStart: '2026-12-26T16:00:00Z',
      lastUpdatedAt: '2026-12-26T17:30:00Z',
      scoreDelayThresholdMs: 40 * 60 * 1000,
    }
    expect(isScoreDelayed(throttledOk, null, now)).toBe(false)
    // 41m old with 40m backend threshold -> delayed
    expect(isScoreDelayed({ ...throttledOk, lastUpdatedAt: '2026-12-26T17:19:00Z' }, null, now)).toBe(true)

    // Stale LIVE matches by format
    const t20Stale = { source: 'CRICKETDATA', format: 'T20', status: 'LIVE', scheduledStart: '2026-12-26T11:59:00Z' }
    const odiStale = { source: 'CRICKETDATA', format: 'ODI', status: 'LIVE', scheduledStart: '2026-12-26T06:59:00Z' }
    const testStale = { source: 'CRICKETDATA', format: 'TEST', status: 'LIVE', scheduledStart: '2026-12-20T17:59:00Z' }
    const t20Ok = { source: 'CRICKETDATA', format: 'T20', status: 'LIVE', scheduledStart: '2026-12-26T13:00:00Z' }
    expect(isResultAwaited(t20Stale, now)).toBe(true)
    expect(isResultAwaited(odiStale, now)).toBe(true)
    expect(isResultAwaited(testStale, now)).toBe(true)
    expect(isResultAwaited(t20Ok, now)).toBe(false)
    expect(isScoreDelayed(t20Stale, null, now)).toBe(false)

    // lastUpdatedIso prefers newest timestamp across lastCheckedAt, snapshot.capturedAt and lastUpdatedAt
    expect(lastUpdatedIso(
      { lastUpdatedAt: '2026-12-26T17:55:00Z' },
      { snapshot: { capturedAt: '2026-12-26T17:00:00Z' } },
    )).toBe('2026-12-26T17:55:00Z')
  })

  it('marks LIVE Test outside its daily play window as Stumps and not delayed', () => {
    const testMatch = {
      source: 'CRICKETDATA',
      format: 'TEST',
      status: 'LIVE',
      scheduledStart: '2026-12-25T08:00:00Z',
      lastUpdatedAt: '2026-12-25T16:50:00Z',
    }
    // 10:00 UTC is inside [07:30, 17:00] -> NOT stumps
    expect(isTestAtStumps(testMatch, Date.parse('2026-12-26T10:00:00Z'))).toBe(false)
    // 02:00 UTC is overnight -> Stumps, and NOT Score delayed
    const overnight = Date.parse('2026-12-26T02:00:00Z')
    expect(isTestAtStumps(testMatch, overnight)).toBe(true)
    expect(isScoreDelayed(testMatch, null, overnight)).toBe(false)
  })
})
