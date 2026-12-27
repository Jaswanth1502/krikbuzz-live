import { Card } from './ui.jsx'
import { oversText } from '../utils/cricket.js'
import { FORMAT_NAMES } from '../utils/players.js'

const cell = 'px-2 py-2.5 text-right tabular-nums'
const year = (date) => date.slice(0, 4)

function Table({ first, columns, rows }) {
  return (
    <div className="-mx-4 -my-4 overflow-x-auto">
      <table className="w-full text-sm">
        <thead className="bg-raised text-xs text-muted">
          <tr>
            <th className="py-2 pl-4 pr-2 text-left font-medium">{first}</th>
            {columns.map(([name]) => <th key={name} className="px-2 py-2 text-right font-medium last:pr-4">{name}</th>)}
          </tr>
        </thead>
        <tbody>
          {rows.map((c) => (
            <tr key={c.format} className="border-b border-line last:border-0">
              <th scope="row" className="whitespace-nowrap py-2.5 pl-4 pr-2 text-left font-semibold">
                {FORMAT_NAMES[c.format] ?? c.format}
                <div className="text-xs font-normal text-muted">
                  {year(c.firstMatch) === year(c.lastMatch) ? year(c.firstMatch) : `${year(c.firstMatch)}–${year(c.lastMatch)}`}
                </div>
              </th>
              {columns.map(([name, value]) => <td key={name} className={`${cell} last:pr-4`}>{value(c) ?? '–'}</td>)}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

const BATTING = [
  ['Matches', (c) => c.matches], ['Innings', (c) => c.batting.innings],
  ['Runs', (c) => <b>{c.batting.runs}</b>], ['Highest', (c) => c.batting.highest],
  ['Average', (c) => c.batting.average?.toFixed(2)], ['Strike rate', (c) => c.batting.strikeRate?.toFixed(2)],
  ['100s', (c) => c.batting.hundreds], ['50s', (c) => c.batting.fifties],
  ['4s', (c) => c.batting.fours], ['6s', (c) => c.batting.sixes],
]
const BOWLING = [
  ['Matches', (c) => c.matches], ['Innings', (c) => c.bowling.innings], ['Overs', (c) => oversText(c.bowling.balls)],
  ['Runs', (c) => c.bowling.runs], ['Wickets', (c) => <b>{c.bowling.wickets}</b>], ['Best', (c) => c.bowling.best],
  ['Average', (c) => c.bowling.average?.toFixed(2)], ['Economy', (c) => c.bowling.economy?.toFixed(2)],
]

/** Career totals per format for real players. The note says what the numbers cover; keep it next to them. */
export default function CareerTables({ careers, note }) {
  const bowled = careers.filter((c) => c.bowling.innings > 0)
  return (
    <>
      <Card title="Batting career"><Table first="Format" columns={BATTING} rows={careers} /></Card>
      {bowled.length > 0 && <Card title="Bowling career"><Table first="Format" columns={BOWLING} rows={bowled} /></Card>}
      <p className="text-xs text-faint">
        {note} Data: <a href="https://cricsheet.org" target="_blank" rel="noreferrer" className="underline">Cricsheet</a>,{' '}
        <a href="https://opendatacommons.org/licenses/by/1-0/" target="_blank" rel="noreferrer" className="underline">ODC-BY 1.0</a>
      </p>
    </>
  )
}
