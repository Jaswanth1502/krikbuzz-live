import { useEffect, useState } from 'react'
import { matchApi } from '../services/api.js'
import { subscribe } from '../services/liveSocket.js'

/** Stored win-probability series plus live updates from /topic/matches/{id}/win-probability. */
export default function useWinProbability(matchId) {
  const [data, setData] = useState(null)
  const [error, setError] = useState(null)

  useEffect(() => {
    let cancelled = false
    const load = () => matchApi.winProbability(matchId)
      .then((d) => !cancelled && setData(d))
      .catch((e) => !cancelled && setError(e.message))
    load()
    const unsub = subscribe(`/topic/matches/${matchId}/win-probability`, (u) => {
      setData((d) => {
        const series = [...(d?.series ?? []).filter((p) => p.sequence !== u.sequence), { sequence: u.sequence, homeWinProbability: u.homeWinProbability }]
          .sort((a, b) => a.sequence - b.sequence)
        return { ...(d ?? {}), available: true, modelVersion: u.modelVersion, evaluated: u.evaluated, series, latest: series[series.length - 1] }
      })
    }, load)
    return () => {
      cancelled = true
      unsub()
    }
  }, [matchId])

  return { data, error }
}
