/** True when a JWT has expired or is about to, or cannot be read. */
export function isTokenExpired(token, nowMs = Date.now()) {
  try {
    const { exp } = JSON.parse(atob(token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')))
    return exp * 1000 - nowMs < 10_000
  } catch {
    return true
  }
}
