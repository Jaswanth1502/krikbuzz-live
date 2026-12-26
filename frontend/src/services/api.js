import apiClient from './apiClient.js'

const get = (url, params) => apiClient.get(url, { params }).then((r) => r.data)
const post = (url, body) => apiClient.post(url, body).then((r) => r.data)
const put = (url, body) => apiClient.put(url, body).then((r) => r.data)
// Gemini can take a minute or more under load; the backend allows 60 s per attempt plus one retry
const AI_TIMEOUT_MS = 150000
const aiGet = (url) => apiClient.get(url, { timeout: AI_TIMEOUT_MS }).then((r) => r.data)
const aiPost = (url, body) => apiClient.post(url, body, { timeout: AI_TIMEOUT_MS }).then((r) => r.data)
const patch = (url, body) => apiClient.patch(url, body).then((r) => r.data)

export const authApi = {
  login: (login, password) => post('/auth/login', { login, password }),
  register: (body) => post('/auth/register', body),
  logout: (refreshToken) => post('/auth/logout', { refreshToken }),
  me: () => get('/users/me'),
  updateMe: (displayName) => patch('/users/me', { displayName }),
}

export const matchApi = {
  list: (params) => get('/matches', params),
  byCategory: (params) => get('/matches/by-category', params),
  get: (id) => get(`/matches/${id}`),
  state: (id) => get(`/matches/${id}/state`),
  scorecard: (id) => get(`/matches/${id}/scorecard`),
  events: (id, afterSeq = 0, limit = 500) => get(`/matches/${id}/events`, { afterSeq, limit }),
  winProbability: (id) => get(`/matches/${id}/win-probability`),
  streams: () => get('/matches/streams'),
  video: (id) => get(`/matches/${id}/video`),
}

export const teamApi = {
  players: (teamId) => get(`/teams/${teamId}/players`),
}

export const playerApi = {
  search: (params) => get('/players', params),
  get: (id) => get(`/players/${id}`),
  stats: (id) => get(`/players/${id}/stats`),
  projection: (id, battingPosition) => get(`/players/${id}/projection`, { battingPosition }),
}

export const predictionApi = {
  submit: (matchId, type, value) => put(`/matches/${matchId}/predictions/${type}`, { value }),
  mine: (matchId) => get(`/matches/${matchId}/predictions/me`),
  summary: (matchId) => get(`/matches/${matchId}/predictions/summary`),
  history: (params) => get('/users/me/predictions', params),
}

export const leaderboardApi = {
  get: (params) => get('/leaderboard', params),
}

export const chatApi = {
  history: (matchId, before) => get(`/matches/${matchId}/chat`, { before, limit: 50 }),
  send: (matchId, content) => post(`/matches/${matchId}/chat`, { content }),
}

export const aiApi = {
  status: () => get('/ai/status'),
  ask: (matchId, question) => aiPost(`/matches/${matchId}/ask`, { question }),
  commentary: (matchId) => get(`/matches/${matchId}/ai/commentary`),
  summary: (matchId, innings) => aiGet(`/matches/${matchId}/ai/summary/${innings}`),
  insights: (matchId) => aiPost(`/matches/${matchId}/ai/insights`),
}

export const adminApi = {
  users: (params) => get('/admin/users', params),
  flaggedChat: () => get('/admin/chat/flagged'),
  hideMessage: (id, reason) => post(`/admin/chat/messages/${id}/hide`, { reason }),
  approveMessage: (id) => post(`/admin/chat/messages/${id}/approve`, {}),
  cricketData: () => get('/admin/integrations/cricketdata'),
  syncCricketData: () => post('/admin/integrations/cricketdata/sync'),
  attachVideo: (matchId, body) => put(`/admin/matches/${matchId}/video`, body),
  saveWatchLink: (matchId, url) => put(`/admin/matches/${matchId}/watch-link`, { url }),
  removeWatchLink: (matchId) => apiClient.delete(`/admin/matches/${matchId}/watch-link`).then(() => null),
  removeVideo: (matchId) => apiClient.delete(`/admin/matches/${matchId}/video`).then(() => null),
  syncCricketDataMatch: (externalId) => post(`/admin/integrations/cricketdata/matches/${encodeURIComponent(externalId)}/sync`),
  syncCricketDataScorecard: (externalId) => post(`/admin/integrations/cricketdata/matches/${encodeURIComponent(externalId)}/scorecard/sync`),
}

export const simulatorApi = {
  demoTeams: () => post('/admin/simulator/demo-teams'),
  create: (body) => post('/admin/simulator/matches', body),
  status: (id) => get(`/admin/simulator/matches/${id}`),
  start: (id) => post(`/admin/simulator/matches/${id}/start`),
  pause: (id) => post(`/admin/simulator/matches/${id}/pause`),
  resume: (id) => post(`/admin/simulator/matches/${id}/resume`),
  step: (id, count = 1) => apiClient.post(`/admin/simulator/matches/${id}/step`, null, { params: { count } }).then((r) => r.data),
}

export const teamsApi = {
  list: (params) => get('/teams', params),
}
