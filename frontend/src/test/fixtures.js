// Small hand-made fixtures in the backend's documented response shapes (not real match data).
export const match = {
  id: 7, source: 'SIMULATED', externalId: null, tournament: null,
  homeTeam: { id: 1, name: 'Demo Emeralds', shortName: 'DEM' }, awayTeam: { id: 2, name: 'Demo Chargers', shortName: 'DCH' },
  format: 'T20', oversPerInnings: 20, venue: 'Demo Ground', scheduledStart: null, status: 'LIVE',
  tossWinnerTeamId: 1, tossDecision: 'BAT', winnerTeamId: null, resultText: null, createdAt: '2026-12-21T10:00:00Z',
}

export const players = { 11: { id: 11, fullName: 'Asha Rao', teamId: 1, teamShortName: 'DEM' }, 12: { id: 12, fullName: 'Ben Ito', teamId: 1, teamShortName: 'DEM' },
  21: { id: 21, fullName: 'Cal Moss', teamId: 2, teamShortName: 'DCH' } }

export const state = {
  phase: 'IN_PLAY', oversPerInnings: 20, homeTeamId: 1, awayTeamId: 2, tossWinnerTeamId: 1, tossDecision: 'BAT',
  innings: [{
    number: 1, battingTeamId: 1, bowlingTeamId: 2, runs: 9, wickets: 1, legalBalls: 4,
    extras: { wides: 1, noBalls: 0, byes: 0, legByes: 0, penalty: 0 }, target: null, completed: false,
    strikerId: 12, nonStrikerId: null, currentBowlerId: 21, freeHitNext: false,
    battingOrder: [11, 12], bowlingOrder: [21],
    batters: { 11: { runs: 4, balls: 2, fours: 1, sixes: 0, out: true, dismissal: 'BOWLED', dismissedBy: 21 },
      12: { runs: 4, balls: 1, fours: 1, sixes: 0, out: false } },
    bowlers: { 21: { legalBalls: 4, runsConceded: 9, wickets: 1, wides: 1, noBalls: 0, maidens: 0, dots: 1 } },
    fallOfWickets: [{ wicket: 1, runs: 5, overs: '0.3', batterId: 11 }], currentOver: ['4', '1wd', '0', 'W', '4'],
  }],
  result: null, snapshot: null,
}

const d = (extra) => JSON.stringify({ kind: 'DELIVERY', bowlerId: 21, strikerId: 11, nonStrikerId: 12, batRuns: 0, extrasType: null, extraRuns: 0, wicketType: null, dismissedId: null, ...extra })
export const events = [
  { sequence: 1, type: 'MATCH_STARTED', payload: '{"kind":"MATCH_STARTED"}' },
  { sequence: 2, type: 'INNINGS_STARTED', payload: '{"kind":"INNINGS_STARTED","battingTeamId":1}' },
  { sequence: 3, type: 'DELIVERY', payload: d({ batRuns: 4 }) },
  { sequence: 4, type: 'DELIVERY', payload: d({ extrasType: 'WIDE', extraRuns: 1 }) },
  { sequence: 5, type: 'DELIVERY', payload: d({}) },
  { sequence: 6, type: 'DELIVERY', payload: d({ wicketType: 'BOWLED', dismissedId: 11 }) },
  { sequence: 7, type: 'BATTER_IN', payload: '{"kind":"BATTER_IN","batterId":12}' },
  { sequence: 8, type: 'DELIVERY', payload: d({ strikerId: 12, batRuns: 4 }) },
]

export function liveValue(overrides = {}) {
  const name = (id) => players[id]?.fullName ?? `#${id}`
  const teamName = (id) => (id === 1 ? match.homeTeam.name : match.awayTeam.name)
  return { match, state, events, players, name, teamName, teamShort: () => '', error: null, loading: false, ...overrides }
}
