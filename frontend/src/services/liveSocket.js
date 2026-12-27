import { Client } from '@stomp/stompjs'
import { refreshSession } from './apiClient.js'
import { useAuthStore } from '../store/authStore.js'
import { isTokenExpired } from '../utils/jwt.js'

/**
 * One shared STOMP connection for the whole app. Subscriptions survive reconnects: they are re-registered
 * on every connect and the caller's onReconnect hook lets it fetch anything missed (see useLiveMatch).
 */
const subscriptions = new Map() // key -> {destination, handler, onReconnect, sub}
let client = null
let nextKey = 1
const statusListeners = new Set()
let status = 'disconnected'

function setStatus(s) {
  status = s
  statusListeners.forEach((l) => l(s))
}

function wsUrl() {
  if (import.meta.env.VITE_WS_URL) return import.meta.env.VITE_WS_URL
  const proto = window.location.protocol === 'https:' ? 'wss' : 'ws'
  return `${proto}://${window.location.host}/ws`
}

function attach(entry, reconnect) {
  entry.sub = client.subscribe(entry.destination, (frame) => {
    try {
      entry.handler(JSON.parse(frame.body))
    } catch {
      // ignore malformed frames
    }
  })
  if (reconnect && entry.onReconnect) entry.onReconnect()
}

function ensureClient() {
  if (client) return client
  let connectedBefore = false
  client = new Client({
    brokerURL: wsUrl(),
    reconnectDelay: 3000,
    heartbeatIncoming: 10000,
    heartbeatOutgoing: 10000,
    beforeConnect: async (self) => {
      // the server refuses an expired token, which would stop live scores; fall back to an anonymous connection
      let token = useAuthStore.getState().accessToken
      if (token && isTokenExpired(token)) token = await refreshSession(token).catch(() => null)
      self.connectHeaders = token ? { Authorization: `Bearer ${token}` } : {}
      setStatus(connectedBefore ? 'reconnecting' : 'connecting')
    },
    onConnect: () => {
      setStatus('connected')
      subscriptions.forEach((e) => attach(e, connectedBefore))
      connectedBefore = true
    },
    onWebSocketClose: () => setStatus('disconnected'),
  })
  client.activate()
  return client
}

export function subscribe(destination, handler, onReconnect) {
  ensureClient()
  const key = nextKey++
  const entry = { destination, handler, onReconnect, sub: null }
  subscriptions.set(key, entry)
  if (client.connected) attach(entry, false)
  return () => {
    try {
      entry.sub?.unsubscribe()
    } catch {
      // connection already gone
    }
    subscriptions.delete(key)
  }
}

export function publish(destination, body) {
  ensureClient()
  if (!client.connected) throw new Error('Live connection is not ready')
  client.publish({ destination, body: JSON.stringify(body) })
}

/** Reconnect with the current token (after login or logout). */
export function resetConnection() {
  if (!client) return
  const c = client
  client = null
  c.deactivate().finally(() => {
    if (subscriptions.size) ensureClient()
  })
}

export function onStatus(listener) {
  statusListeners.add(listener)
  listener(status)
  return () => statusListeners.delete(listener)
}
