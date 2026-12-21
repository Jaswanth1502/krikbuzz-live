import axios from 'axios'

/** Shared Axios instance. In dev, Vite proxies /api to the Spring Boot backend. */
const apiClient = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api/v1',
  timeout: 10000,
})

export default apiClient
