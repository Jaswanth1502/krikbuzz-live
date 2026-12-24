import { create } from 'zustand'
import { persist } from 'zustand/middleware'

export const THEMES = ['night', 'day']

/** Night is the default; the fan's choice is remembered in localStorage (read before first paint in index.html). */
export const useThemeStore = create(
  persist(
    (set) => ({
      theme: 'night',
      setTheme: (theme) => set({ theme: THEMES.includes(theme) ? theme : 'night' }),
      toggle: () => set((s) => ({ theme: s.theme === 'night' ? 'day' : 'night' })),
    }),
    { name: 'krikbuzz-theme' },
  ),
)
