import { useEffect, useRef } from 'react'

/** Calls {@code callback} every {@code intervalMs} while the browser tab is visible. */
export default function useVisibleInterval(callback, intervalMs) {
  const saved = useRef(callback)

  useEffect(() => {
    saved.current = callback
  }, [callback])

  useEffect(() => {
    if (!intervalMs || intervalMs <= 0) return undefined
    const id = setInterval(() => {
      if (typeof document !== 'undefined' && document.visibilityState !== 'visible') return
      saved.current()
    }, intervalMs)
    return () => clearInterval(id)
  }, [intervalMs])
}
