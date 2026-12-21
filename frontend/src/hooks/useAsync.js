import { useCallback, useEffect, useRef, useState } from 'react'
import { errorMessage } from '../services/apiClient.js'

/** Runs an async loader and tracks {data, error, loading}; reload() re-runs it. */
export default function useAsync(loader, deps = []) {
  const [state, setState] = useState({ data: null, error: null, loading: true })
  const active = useRef(0)
  // eslint-disable-next-line react-hooks/exhaustive-deps
  const run = useCallback(loader, deps)

  const reload = useCallback(() => {
    const id = ++active.current
    setState((s) => ({ ...s, loading: true, error: null }))
    return run()
      .then((data) => id === active.current && setState({ data, error: null, loading: false }))
      .catch((e) => id === active.current && setState({ data: null, error: errorMessage(e), loading: false }))
  }, [run])

  useEffect(() => {
    reload()
    return () => {
      active.current++
    }
  }, [reload])

  return { ...state, reload, setData: (data) => setState((s) => ({ ...s, data })) }
}
