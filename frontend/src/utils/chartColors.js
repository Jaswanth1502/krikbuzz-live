import { useThemeStore } from '../store/themeStore.js'

/*
 * Team colours per theme. Colour follows the team: home is always slot 1, away slot 2. Each pair passed the dataviz
 * palette validator (lightness band, chroma, colour-blind separation, normal-vision floor, contrast) against its
 * card surface: Night #FF4B3A / #2B9BE0 on #141417, Day #A8323B / #2F6FB5 on #FFFCF5.
 */
export const CHART_THEMES = {
  night: { home: '#ff4b3a', away: '#2b9be0', grid: '#26262b', axis: '#9b9ba5' },
  day: { home: '#a8323b', away: '#2f6fb5', grid: '#e2d8c4', axis: '#6f675b' },
}

export function useChartColors() {
  const theme = useThemeStore((s) => s.theme)
  return CHART_THEMES[theme] || CHART_THEMES.night
}
