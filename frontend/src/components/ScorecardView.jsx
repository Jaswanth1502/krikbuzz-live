import { useState } from 'react'
import { Link } from 'react-router-dom'

const num = 'px-1 py-2.5 text-right tabular-nums'
const head = 'px-1 py-2 text-right font-medium'

function PlayerName({ player }) {
  const text = <>{player.name}{player.batting ? ' *' : ''}</>
  return player.href ? <Link to={player.href} className="hover:text-accent-text">{text}</Link> : text
}

function Batting({ inn }) {
  return (
    <table className="w-full table-fixed text-sm">
      <thead className="bg-raised text-xs text-muted">
        <tr>
          <th className="py-2 pl-4 text-left font-medium">Batter</th>
          <th className={`${head} w-9 md:w-16`}>R</th>
          <th className={`${head} w-9 md:w-16`}>B</th>
          <th className={`${head} w-8 md:w-16`}>4s</th>
          <th className={`${head} w-8 md:w-16`}>6s</th>
          <th className={`${head} w-16 pr-4 md:w-24`}>SR</th>
        </tr>
      </thead>
      <tbody>
        {inn.batting.map((b, i) => (
          <tr key={b.name + i} className={`border-b border-line ${b.batting ? 'bg-raised/60' : ''}`}>
            <td className="py-2.5 pl-4 pr-2">
              <div className="font-semibold"><PlayerName player={b} /></div>
              <div className="text-xs text-muted">{b.dismissal}</div>
            </td>
            <td className={`${num} font-bold`}>{b.runs}</td>
            <td className={`${num} text-soft`}>{b.balls}</td>
            <td className={`${num} text-soft`}>{b.fours}</td>
            <td className={`${num} text-soft`}>{b.sixes}</td>
            <td className={`${num} pr-4 text-soft`}>{b.strikeRate}</td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

function Bowling({ rows }) {
  return (
    <table className="w-full table-fixed text-sm">
      <thead className="bg-raised text-xs text-muted">
        <tr>
          <th className="py-2 pl-4 text-left font-medium">Bowler</th>
          <th className={`${head} w-10 md:w-16`}>O</th>
          <th className={`${head} w-8 md:w-16`}>M</th>
          <th className={`${head} w-9 md:w-16`}>R</th>
          <th className={`${head} w-8 md:w-16`}>W</th>
          <th className={`${head} hidden w-16 md:table-cell`}>Wd</th>
          <th className={`${head} hidden w-16 md:table-cell`}>Nb</th>
          <th className={`${head} w-16 pr-4 md:w-24`}>Econ</th>
        </tr>
      </thead>
      <tbody>
        {rows.map((b, i) => (
          <tr key={b.name + i} className="border-b border-line last:border-0">
            <td className="py-2.5 pl-4 pr-2 font-semibold"><PlayerName player={b} /></td>
            <td className={`${num} text-soft`}>{b.overs}</td>
            <td className={`${num} text-soft`}>{b.maidens}</td>
            <td className={`${num} text-soft`}>{b.runs}</td>
            <td className={`${num} font-bold`}>{b.wickets}</td>
            <td className={`${num} hidden text-soft md:table-cell`}>{b.wides}</td>
            <td className={`${num} hidden text-soft md:table-cell`}>{b.noBalls}</td>
            <td className={`${num} pr-4 text-soft`}>{b.economy}</td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

function Row({ label, detail, value }) {
  return (
    <div className="flex items-baseline justify-between gap-4 border-b border-line px-4 py-2.5 text-sm">
      <span className="font-semibold">{label}</span>
      <span><b className="tabular-nums">{value}</b>{detail && <span className="ml-2 text-xs text-muted">{detail}</span>}</span>
    </div>
  )
}

function InningsPanel({ inn, note }) {
  return (
    <>
      {inn.batting.length > 0 && <Batting inn={inn} />}
      {inn.extras != null && <Row label="Extras" value={inn.extras} detail={inn.extrasDetail} />}
      <Row label="Total" value={`${inn.runs}/${inn.wickets}`}
        detail={[inn.overs && `${inn.overs} ov`, `RR ${inn.runRate}`, inn.target && `Target ${inn.target}`].filter(Boolean).join(' · ')} />
      {inn.toBat?.length > 0 && (
        <div className="border-b border-line px-4 py-2.5 text-sm">
          <div className="font-semibold">{inn.inProgress ? 'Yet to bat' : 'Did not bat'}</div>
          <div className="mt-0.5 text-xs text-muted">{inn.toBat.join(', ')}</div>
        </div>
      )}
      {inn.bowling.length > 0 && <Bowling rows={inn.bowling} />}
      {inn.fallOfWickets?.length > 0 && (
        <div className="border-t border-line">
          <h3 className="bg-raised px-4 py-2 text-xs font-medium text-muted">Fall of wickets</h3>
          <ul className="flex flex-wrap gap-x-5 gap-y-1.5 px-4 py-3 text-sm">
            {inn.fallOfWickets.map((f) => (
              <li key={f.wicket}><b className="tabular-nums">{f.runs}-{f.wicket}</b> <span className="text-xs text-muted">{f.name}, {f.overs} ov</span></li>
            ))}
          </ul>
        </div>
      )}
      {note && <p className="border-t border-line px-4 py-3 text-xs text-muted">{note}</p>}
    </>
  )
}

/**
 * Scorecard with one tab per innings, as on Google and other cricket apps. A match in progress opens on the
 * innings being played, a finished one on the first innings, until the reader picks a tab.
 */
export default function ScorecardView({ innings, live, note }) {
  const [picked, setPicked] = useState(null)
  const active = Math.min(picked ?? (live ? innings.length - 1 : 0), innings.length - 1)

  const onKeyDown = (e) => {
    const step = { ArrowRight: 1, ArrowLeft: -1 }[e.key]
    if (!step) return
    const next = (active + step + innings.length) % innings.length
    setPicked(next)
    e.currentTarget.children[next].focus()
  }

  return (
    <section className="kb-card overflow-hidden bg-panel ring-1 ring-line">
      <div role="tablist" aria-label="Innings" onKeyDown={onKeyDown} className="flex overflow-x-auto border-b border-line-strong">
        {innings.map((inn, i) => (
          <button key={inn.key} type="button" role="tab" id={`innings-tab-${i}`} aria-selected={i === active}
            aria-controls="innings-panel" tabIndex={i === active ? 0 : -1} onClick={() => setPicked(i)}
            className={`min-w-36 flex-1 border-b-[3px] px-4 py-3 text-left transition ${i === active ? 'border-accent' : 'border-transparent text-muted hover:bg-raised'}`}>
            <span className="block truncate text-sm font-semibold">{inn.title}</span>
            <span className="kb-display text-xl tabular-nums">{inn.runs}/{inn.wickets}</span>
            {inn.overs && <span className="ml-1.5 text-xs">({inn.overs} ov)</span>}
          </button>
        ))}
      </div>
      <div role="tabpanel" id="innings-panel" aria-labelledby={`innings-tab-${active}`}>
        <InningsPanel inn={innings[active]} note={note} />
      </div>
    </section>
  )
}
