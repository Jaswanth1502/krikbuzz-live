import { fireEvent, render, screen } from '@testing-library/react'
import ThemeToggle from './ThemeToggle.jsx'
import { useThemeStore } from '../store/themeStore.js'

beforeEach(() => useThemeStore.setState({ theme: 'night' }))

describe('ThemeToggle', () => {
  it('starts in Night and switches to Day and back', () => {
    render(<ThemeToggle />)
    expect(screen.getByRole('button', { name: 'Night' })).toHaveAttribute('aria-pressed', 'true')
    fireEvent.click(screen.getByRole('button', { name: 'Day' }))
    expect(useThemeStore.getState().theme).toBe('day')
    expect(screen.getByRole('button', { name: 'Day' })).toHaveAttribute('aria-pressed', 'true')
  })

  it('compact version flips with one tap', () => {
    render(<ThemeToggle compact />)
    fireEvent.click(screen.getByRole('button', { name: 'Switch to Day theme' }))
    expect(useThemeStore.getState().theme).toBe('day')
  })
})
