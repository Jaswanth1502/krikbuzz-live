import { ballLabel, ballTone, deliveriesFromEvents, oversText } from './cricket.js'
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
})
