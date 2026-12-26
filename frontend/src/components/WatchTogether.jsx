import FanChat from './FanChat.jsx'
import { StatusPill } from './MatchBadges.jsx'
import VideoPlayer from './VideoPlayer.jsx'
import { formatScoreLines, scoresForTeam } from '../utils/cricket.js'

/** Compact score under the video, so the score, the picture and the chat fit on one screen. */
function ScoreStrip({ match, state }) {
  const status = match.resultText || state?.snapshot?.statusText || match.statusText
  return (
    <section className="kb-card bg-panel px-4 py-2 ring-1 md:py-3 ring-line" aria-label="Score">
      <div className="grid gap-x-8 sm:grid-cols-2">
        {[match.homeTeam, match.awayTeam].map((team) => {
          const score = formatScoreLines(scoresForTeam(match, state, team))
          return (
            <div key={team.id} className="flex items-baseline justify-between gap-3">
              <span className="truncate font-semibold">{team.name}</span>
              <span className="kb-display shrink-0 text-xl tabular-nums">
                {score?.primary ?? '–'}
                {score?.overs && <span className="ml-1.5 font-sans text-xs font-medium normal-case not-italic text-muted">({score.overs})</span>}
              </span>
            </div>
          )
        })}
      </div>
      <div className="mt-1 flex items-center gap-2 text-sm">
        <StatusPill status={match.status} />
        {status && <span className="font-semibold text-live">{status}</span>}
      </div>
    </section>
  )
}

/** Video and Fan chat together: side by side on a computer, video on top of the chat on a phone. */
export default function WatchTogether({ match, state }) {
  return (
    <div className="grid gap-3 lg:grid-cols-3 lg:gap-4">
      <div className="space-y-3 lg:col-span-2">
        <VideoPlayer match={match} />
        <ScoreStrip match={match} state={state} />
      </div>
      <div className="relative h-[calc(100dvh-35.5rem)] min-h-[17rem] lg:h-auto lg:min-h-[26rem]">
        <div className="h-full lg:absolute lg:inset-0"><FanChat match={match} fill /></div>
      </div>
    </div>
  )
}
