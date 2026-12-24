import { Moon, Sun } from 'lucide-react'
import { useThemeStore } from '../store/themeStore.js'

/** Day / Night switch. Full labels on wide screens, a single icon button on phones. */
export default function ThemeToggle({ compact = false }) {
  const { theme, setTheme, toggle } = useThemeStore()
  if (compact) {
    const next = theme === 'night' ? 'Day' : 'Night'
    return (
      <button type="button" onClick={toggle} aria-label={`Switch to ${next} theme`}
        className="grid h-9 w-9 place-items-center rounded-full text-accent-text ring-1 ring-line-strong">
        {theme === 'night' ? <Moon className="h-4 w-4" aria-hidden="true" /> : <Sun className="h-4 w-4" aria-hidden="true" />}
      </button>
    )
  }
  const opt = (value, label, Icon) => (
    <button type="button" onClick={() => setTheme(value)} aria-pressed={theme === value}
      className={`flex items-center gap-1 rounded-full px-3 py-1 text-xs font-semibold ${theme === value ? 'bg-accent text-on-accent' : 'text-muted hover:text-ink'}`}>
      <Icon className="h-3.5 w-3.5" aria-hidden="true" />{label}
    </button>
  )
  return (
    <div role="group" aria-label="Theme" className="flex rounded-full p-0.5 ring-1 ring-line-strong">
      {opt('day', 'Day', Sun)}
      {opt('night', 'Night', Moon)}
    </div>
  )
}
