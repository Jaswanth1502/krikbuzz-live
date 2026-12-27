export const FORMAT_NAMES = {
  TEST: 'Test', ODI: 'ODI', T20I: 'T20I', IPL: 'IPL', WPL: 'WPL', OTHER_FIRST_CLASS: 'Other first-class',
  OTHER_ONE_DAY: 'Other one-day', OTHER_T20: 'Other T20',
}

export const googleSearchUrl = (name) => `https://www.google.com/search?${new URLSearchParams({ q: `${name} cricketer` })}`

/** One line under a player's name: real players have a country or team, demo players a demo team and a role. */
export function playerSubtitle(p) {
  if (!p.careerMatches) {
    return `${p.teamShortName ?? 'No team'} · ${p.role?.replace('_', ' ').toLowerCase() ?? 'role unknown'}`
  }
  const team = p.country || p.latestTeam
  return `${team}${p.gender === 'female' ? ' women' : ''} · ${p.careerMatches} ${p.careerMatches === 1 ? 'match' : 'matches'}`
}
