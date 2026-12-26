import { act, renderHook, waitFor } from '@testing-library/react'
import { vi } from 'vitest'
import useLiveMatch from './useLiveMatch.js'
import { matchApi, teamApi } from '../services/api.js'
import { subscribe } from '../services/liveSocket.js'
import { events, match, state } from '../test/fixtures.js'

vi.mock('../services/api.js', () => ({ matchApi: { get: vi.fn(), state: vi.fn(), events: vi.fn() }, teamApi: { players: vi.fn() } }))
vi.mock('../services/liveSocket.js', () => ({ subscribe: vi.fn() }))

describe('useLiveMatch', () => {
  let onMessage
  let onReconnect

  beforeEach(() => {
    vi.clearAllMocks()
    matchApi.get.mockResolvedValue(match)
    matchApi.state.mockResolvedValue({ matchId: 7, lastSequence: 8, state })
    teamApi.players.mockResolvedValue([])
    matchApi.events.mockImplementation((id, after) => Promise.resolve(events.filter((e) => e.sequence > after)))
    subscribe.mockImplementation((dest, h, r) => { onMessage = h; onReconnect = r; return () => {} })
  })

  it('loads the event log, applies in-order messages and catches up after a gap', async () => {
    const { result } = renderHook(() => useLiveMatch(7))
    await waitFor(() => expect(result.current.events).toHaveLength(8))
    expect(subscribe).toHaveBeenCalledWith('/topic/matches/7', expect.any(Function), expect.any(Function))

    act(() => onMessage({ sequence: 9, type: 'DELIVERY', payload: { kind: 'DELIVERY', batRuns: 1 } }))
    expect(result.current.events.at(-1).sequence).toBe(9)
    act(() => onMessage({ sequence: 9, type: 'DELIVERY', payload: {} })) // duplicate ignored
    expect(result.current.events).toHaveLength(9)

    // sequence 10 was missed; 11 arrives -> fetch everything after 9 from the server
    matchApi.events.mockImplementation((id, after) => Promise.resolve(after === 9 ? [
      { sequence: 10, type: 'DELIVERY', payload: '{}' }, { sequence: 11, type: 'DELIVERY', payload: '{}' }] : []))
    act(() => onMessage({ sequence: 11, type: 'DELIVERY', payload: {} }))
    await waitFor(() => expect(result.current.events.map((e) => e.sequence).slice(-3)).toEqual([9, 10, 11]))
    expect(matchApi.events).toHaveBeenCalledWith(7, 9, 500)
  })

  it('replays missed events after a reconnect', async () => {
    const { result } = renderHook(() => useLiveMatch(7))
    await waitFor(() => expect(result.current.events).toHaveLength(8))
    matchApi.events.mockImplementation((id, after) => Promise.resolve(after === 8 ? [{ sequence: 9, type: 'DELIVERY', payload: '{}' }] : []))
    await act(async () => onReconnect())
    await waitFor(() => expect(result.current.events).toHaveLength(9))
  })

  it('refreshes match and state every 60s only while the tab is visible', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    try {
      const { result } = renderHook(() => useLiveMatch(7))
      await waitFor(() => expect(result.current.match).not.toBeNull())
      const getCallsBefore = matchApi.get.mock.calls.length
      const stateCallsBefore = matchApi.state.mock.calls.length

      Object.defineProperty(document, 'visibilityState', { configurable: true, value: 'hidden' })
      act(() => { vi.advanceTimersByTime(60_000) })
      expect(matchApi.get.mock.calls.length).toBe(getCallsBefore)
      expect(matchApi.state.mock.calls.length).toBe(stateCallsBefore)

      Object.defineProperty(document, 'visibilityState', { configurable: true, value: 'visible' })
      act(() => { vi.advanceTimersByTime(60_000) })
      await waitFor(() => expect(matchApi.get.mock.calls.length).toBe(getCallsBefore + 1))
      await waitFor(() => expect(matchApi.state.mock.calls.length).toBe(stateCallsBefore + 1))
    } finally {
      vi.useRealTimers()
    }
  })
})
