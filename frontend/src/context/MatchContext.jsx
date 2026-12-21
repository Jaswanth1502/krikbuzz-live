import { createContext, useContext } from 'react'

/** The live match (from useLiveMatch) shared by all tabs of the match centre. */
export const MatchContext = createContext(null)

export function useMatch() {
  const ctx = useContext(MatchContext)
  if (!ctx) throw new Error('useMatch must be used inside the match centre')
  return ctx
}
