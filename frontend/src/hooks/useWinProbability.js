import { useEffect, useState } from 'react'
import { matchApi } from '../services/api.js'
import { subscribe } from '../services/liveSocket.js'

const MIN_SWING = 0.08

function computeTurningPoints(series) {
  const swings = []
  for (let i = 1; i < series.length; i++) {
    const before = series[i - 1].homeWinProbability
    const after = series[i].homeWinProbability
    const delta = after - before
    if (Math.abs(delta) >= MIN_SWING) {
      swings.push({ sequence: series[i].sequence, before, after, swing: delta })
    }
  }
  return swings.sort((a, b) => Math.abs(b.swing) - Math.abs(a.swing)).slice(0, 5)
}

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
        return {
          ...(d ?? {}),
          available: true,
          modelVersion: u.modelVersion,
          evaluated: u.evaluated,
          note: d?.note ?? 'Model trained on Cricsheet international T20 data; no team-strength inputs',
          series,
          latest: series[series.length - 1],
          turningPoints: computeTurningPoints(series),
        }
      })
    }, load)
    return () => {
      cancelled = true
      unsub()
    }
  }, [matchId])

  return { data, error }
}
