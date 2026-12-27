import { countdownText, isNoResult, isResultAwaited, statusLine } from './cricket.js'
import { isTokenExpired } from './jwt.js'

const now = Date.parse('2026-12-27T16:00:00Z')
const real = (over) => ({ source: 'CRICKETDATA', format: 'T20', status: 'SCHEDULED', ...over })

it('flags a real fixture whose result never arrived', () => {
  expect(isResultAwaited(real({ scheduledStart: '2026-12-26T10:00:00Z' }), now)).toBe(true)
  expect(isResultAwaited(real({ scheduledStart: '2026-12-28T10:00:00Z' }), now)).toBe(false)
  expect(isResultAwaited(real({ status: 'COMPLETED', scheduledStart: '2026-12-26T10:00:00Z' }), now)).toBe(false)
  expect(countdownText(new Date(Date.now() - 86_400_000).toISOString())).toBe('')
})

it('drops the GMT start text of upcoming matches but keeps live and result text', () => {
  expect(statusLine(real({ statusText: 'Match starts at Dec 29, 14:00 GMT' }))).toBe('')
  expect(statusLine(real({ statusText: 'Start delayed by rain' }))).toBe('Start delayed by rain')
  expect(statusLine(real({ status: 'LIVE', statusText: 'old' }), { snapshot: { statusText: 'Need 44 runs' } })).toBe('Need 44 runs')
})

it('tells a washed-out match from a result', () => {
  expect(isNoResult(real({ status: 'COMPLETED', resultText: 'No result (due to rain)' }))).toBe(true)
  expect(isNoResult(real({ status: 'COMPLETED', resultText: 'Match tied' }))).toBe(false)
})

it('reads the expiry of an access token', () => {
  const token = (exp) => `h.${btoa(JSON.stringify({ exp }))}.s`
  expect(isTokenExpired(token(now / 1000 + 600), now)).toBe(false)
  expect(isTokenExpired(token(now / 1000 - 1), now)).toBe(true)
  expect(isTokenExpired('garbage', now)).toBe(true)
})
