import { create } from 'zustand'
import { persist } from 'zustand/middleware'

/**
 * Signed-in session. Tokens live in localStorage so a reload keeps the user signed in; the access token is
 * short-lived and refreshed by apiClient when it expires.
 */
export const useAuthStore = create(
  persist(
    (set) => ({
      accessToken: null,
      refreshToken: null,
      user: null,
      setSession: (auth) =>
        set({ accessToken: auth.accessToken, refreshToken: auth.refreshToken, user: auth.user }),
      setUser: (user) => set({ user }),
      clear: () => set({ accessToken: null, refreshToken: null, user: null }),
    }),
    { name: 'krikbuzz-auth' },
  ),
)

export const isAdmin = (user) => user?.role === 'ADMIN'
