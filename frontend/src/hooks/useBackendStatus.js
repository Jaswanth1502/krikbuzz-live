import { useEffect, useState } from 'react'
import { fetchBackendInfo } from '../services/systemService.js'

export default function useBackendStatus() {
  const [state, setState] = useState({ status: 'loading', info: null, error: null })

  useEffect(() => {
    let active = true
    fetchBackendInfo()
      .then((info) => active && setState({ status: 'online', info, error: null }))
      .catch((error) => active && setState({ status: 'offline', info: null, error: error.message }))
    return () => {
      active = false
    }
  }, [])

  return state
}
