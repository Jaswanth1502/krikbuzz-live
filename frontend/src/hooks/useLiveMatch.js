import { useCallback, useEffect, useRef, useState } from 'react'
import { matchApi, teamApi } from '../services/api.js'
import { errorMessage } from '../services/apiClient.js'
import { subscribe } from '../services/liveSocket.js'
import useVisibleInterval from './useVisibleInterval.js'

const MATCH_REFRESH_MS = 60_000

/**
 * Live view of one match: metadata, full score state, the event log and player names.
 * Live messages carry a sequence number; on a gap or a reconnect the missing events are fetched from
 * /events?afterSeq= and the state is reloaded, so the view always converges on what the server stored.
 */
export default function useLiveMatch(matchId) {
  const [match, setMatch] = useState(null)
  const [state, setState] = useState(null)
  const [events, setEvents] = useState([])
  const [players, setPlayers] = useState({})
  const [error, setError] = useState(null)
  const [loading, setLoading] = useState(true)
  const [notFound, setNotFound] = useState(false)
  const [attempt, setAttempt] = useState(0)
  const lastSeq = useRef(0)
  const reloadTimer = useRef(null)

  const loadState = useCallback(async () => {
    const s = await matchApi.state(matchId)
    setState(s.state)
    return s
  }, [matchId])

  const catchUp = useCallback(async () => {
    let after = lastSeq.current
    for (;;) {
      const batch = await matchApi.events(matchId, after, 500)
      if (!batch.length) break
      // filter now, not inside the state updater: the ref moves on before React runs the updater
      const fresh = batch.filter((e) => e.sequence > lastSeq.current)
      if (fresh.length) setEvents((prev) => [...prev, ...fresh])
      after = batch[batch.length - 1].sequence
      lastSeq.current = Math.max(lastSeq.current, after)
      if (batch.length < 500) break
    }
    await loadState()
  }, [matchId, loadState])

  useEffect(() => {
    let cancelled = false
    lastSeq.current = 0
    setEvents([])
    setLoading(true)
    setError(null)
    setNotFound(false)
    ;(async () => {
      try {
        const m = await matchApi.get(matchId)
        if (cancelled) return
        setMatch(m)
        const squads = await Promise.all([teamApi.players(m.homeTeam.id), teamApi.players(m.awayTeam.id)])
          .catch(() => [[], []])
        if (!cancelled) setPlayers(Object.fromEntries(squads.flat().map((p) => [p.id, p])))
        await catchUp()
      } catch (e) {
        if (cancelled) return
        setNotFound(e.response?.status === 404 || e.response?.status === 400)
        setError(errorMessage(e))
      } finally {
        if (!cancelled) setLoading(false)
      }
    })()

    const unsubscribe = subscribe(`/topic/matches/${matchId}`, (msg) => {
      if (msg.sequence <= lastSeq.current) return
      if (msg.sequence !== lastSeq.current + 1) {
        catchUp().catch(() => {})
        return
      }
      lastSeq.current = msg.sequence
      setEvents((prev) => [...prev, { sequence: msg.sequence, type: msg.type, payload: JSON.stringify(msg.payload) }])
      // the live message has the score line; reload the full state at most every 400 ms for the scorecard
      // (a throttle, not a debounce: with fast simulations a debounce would never fire)
      if (!reloadTimer.current) {
        reloadTimer.current = setTimeout(() => {
          reloadTimer.current = null
          loadState().catch(() => {})
        }, 400)
      }
      if (msg.type === 'MATCH_COMPLETED' || msg.type === 'MATCH_STARTED') matchApi.get(matchId).then(setMatch).catch(() => {})
    }, () => catchUp().catch(() => {}))

    return () => {
      cancelled = true
      clearTimeout(reloadTimer.current)
      reloadTimer.current = null
      unsubscribe()
    }
  }, [matchId, catchUp, loadState, attempt])

  const name = useCallback((id) => players[id]?.fullName ?? (id ? `#${id}` : '—'), [players])
  const teamName = useCallback(
    (id) => (match ? (id === match.homeTeam.id ? match.homeTeam.name : id === match.awayTeam.id ? match.awayTeam.name : '—') : '—'),
    [match],
  )
  const teamShort = useCallback(
    (id) => (match ? (id === match.homeTeam.id ? match.homeTeam.shortName : match.awayTeam.shortName) : ''),
    [match],
  )

  const reloadMatch = useCallback(() => matchApi.get(matchId).then(setMatch), [matchId])

  // Every 60 s while visible, fetch anything the live connection missed
  useVisibleInterval(() => {
    matchApi.get(matchId).then(setMatch).catch(() => {})
    catchUp().catch(() => {})
  }, MATCH_REFRESH_MS)

  return { match, state, events, players, name, teamName, teamShort, error, loading, notFound, retry: () => setAttempt((n) => n + 1), reloadMatch }
}
