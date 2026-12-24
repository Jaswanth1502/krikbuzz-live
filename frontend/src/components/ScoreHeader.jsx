import BallChip from './BallChip.jsx'
import { SourcePill, StatusPill } from './MatchBadges.jsx'
import { oversText, runRate } from '../utils/cricket.js'

/** The premium scoreboard strip shown on every match page. */
export default function ScoreHeader({ live }) {
  const { match, state, teamName, name } = live
  if (!match) return null
  const innings = state?.innings ?? []
  const current = innings[innings.length - 1]
  const scoreFor = (teamId) => innings.filter((i) => i.battingTeamId === teamId)
  const snapshot = state?.snapshot

  const teamRow = (team) => {
    const inns = scoreFor(team.id)
    return (
      <div className="flex items-baseline justify-between gap-4">
        <span className="kb-display text-xl md:text-2xl">{team.name}</span>
        <span className="kb-display text-2xl tabular-nums md:text-4xl">
          {inns.length ? inns.map((i) => `${i.runs}/${i.wickets}`).join(' & ') : '–'}
          {inns.length > 0 && <span className="ml-2 font-sans text-sm font-medium normal-case not-italic tracking-normal text-muted">({oversText(inns[inns.length - 1].legalBalls)} ov)</span>}
        </span>
      </div>
    )
  }

  return (
    <div className="kb-card bg-panel p-4 ring-1 ring-line md:p-5">
      <div className="mb-3 flex flex-wrap items-center gap-2 text-xs text-muted">
        <StatusPill status={match.status} />
        <SourcePill source={match.source} />
        <span>{match.format}{match.oversPerInnings ? ` · ${match.oversPerInnings} overs` : ''}</span>
        {match.venue && <span>· {match.venue}</span>}
      </div>
      <div className="space-y-2">
        {teamRow(match.homeTeam)}
        {teamRow(match.awayTeam)}
      </div>
      {current && !current.completed && state.phase !== 'COMPLETED' && (
        <div className="mt-4 grid gap-3 border-t border-line pt-4 text-sm sm:grid-cols-3">
          <div>
            <div className="text-muted">Batting</div>
            <div>{name(current.strikerId)}* · {current.batters?.[current.strikerId]?.runs ?? 0} ({current.batters?.[current.strikerId]?.balls ?? 0})</div>
            <div className="text-soft">{name(current.nonStrikerId)} · {current.batters?.[current.nonStrikerId]?.runs ?? 0} ({current.batters?.[current.nonStrikerId]?.balls ?? 0})</div>
          </div>
          <div>
            <div className="text-muted">Bowling</div>
            <div>{name(current.currentBowlerId)}</div>
            <div className="text-soft">CRR {runRate(current.runs, current.legalBalls)}
              {current.target && ` · need ${Math.max(0, current.target - current.runs)} from ${Math.max(0, state.oversPerInnings * 6 - current.legalBalls)}`}
            </div>
          </div>
          <div>
            <div className="text-muted">This over</div>
            <div className="mt-1 flex flex-wrap gap-1">
              {(current.currentOver ?? []).map((b, i) => <BallChip key={i} label={b} />)}
              {current.freeHitNext && <span className="text-xs text-warn">Free hit next</span>}
            </div>
          </div>
        </div>
      )}
      {(match.resultText || state?.result?.text) && (
        <p className="mt-4 font-semibold text-accent-text">{match.resultText || state.result.text}</p>
      )}
      {snapshot && (
        <p className="mt-3 text-xs text-muted">
          Provider score{snapshot.statusText ? `: ${snapshot.statusText}` : ''} · updated {new Date(snapshot.capturedAt).toLocaleTimeString()}
        </p>
      )}
      {state?.tossWinnerTeamId && (
        <p className="mt-2 text-xs text-muted">{teamName(state.tossWinnerTeamId)} won the toss and chose to {state.tossDecision?.toLowerCase()}.</p>
      )}
    </div>
  )
}
