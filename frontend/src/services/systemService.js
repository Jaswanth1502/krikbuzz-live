import apiClient from './apiClient.js'

export async function fetchBackendInfo() {
  const { data } = await apiClient.get('/info')
  return data
}
