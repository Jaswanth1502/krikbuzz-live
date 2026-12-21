// Load test: fans reading a live match over HTTP while others follow it over STOMP/WebSocket.
// Usage: k6 run -e BASE_URL=http://localhost:8080 -e MATCH_ID=<live simulated match> k6-live-match.js
import http from 'k6/http'
import { check, sleep } from 'k6'
import { Counter, Trend } from 'k6/metrics'
import { WebSocket } from 'k6/websockets'

const BASE = __ENV.BASE_URL || 'http://localhost:8080'
const WS = BASE.replace(/^http/, 'ws') + '/ws'
const MATCH = __ENV.MATCH_ID
const liveMessages = new Counter('live_messages_received')
const firstMessage = new Trend('ws_time_to_first_message', true)

export const options = {
  scenarios: {
    readers: { executor: 'constant-vus', vus: Number(__ENV.READERS || 50), duration: __ENV.DURATION || '30s', exec: 'reader' },
    followers: { executor: 'constant-vus', vus: Number(__ENV.FOLLOWERS || 50), duration: __ENV.DURATION || '30s', exec: 'follower' },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    'http_req_duration{name:state}': ['p(95)<300'],
    'http_req_duration{name:events}': ['p(95)<300'],
    'http_req_duration{name:matches}': ['p(95)<300'],
    'http_req_duration{name:leaderboard}': ['p(95)<300'],
    live_messages_received: ['count>0'],
  },
}

export function setup() {
  if (!MATCH) throw new Error('Set MATCH_ID to a LIVE simulated match')
  const m = http.get(`${BASE}/api/v1/matches/${MATCH}`).json()
  if (m.status !== 'LIVE') throw new Error(`Match ${MATCH} is ${m.status}, not LIVE`)
}

export function reader() {
  const r = http.batch([
    ['GET', `${BASE}/api/v1/matches?status=LIVE`, null, { tags: { name: 'matches' } }],
    ['GET', `${BASE}/api/v1/matches/${MATCH}/state`, null, { tags: { name: 'state' } }],
    ['GET', `${BASE}/api/v1/matches/${MATCH}/events?afterSeq=0&limit=500`, null, { tags: { name: 'events' } }],
    ['GET', `${BASE}/api/v1/leaderboard`, null, { tags: { name: 'leaderboard' } }],
  ])
  check(r, { 'all 200': (rs) => rs.every((x) => x.status === 200) })
  sleep(1)
}

export function follower() {
  const started = Date.now()
  let got = false
  const ws = new WebSocket(WS)
  ws.onopen = () => ws.send('CONNECT\naccept-version:1.2\nheart-beat:0,0\n\n\0')
  ws.onmessage = (e) => {
    const frame = String(e.data)
    if (frame.startsWith('CONNECTED')) {
      ws.send(`SUBSCRIBE\nid:sub-0\ndestination:/topic/matches/${MATCH}\n\n\0`)
    } else if (frame.startsWith('MESSAGE')) {
      liveMessages.add(1)
      if (!got) {
        got = true
        firstMessage.add(Date.now() - started)
      }
    }
  }
  setTimeout(() => ws.close(), 10000)
}
