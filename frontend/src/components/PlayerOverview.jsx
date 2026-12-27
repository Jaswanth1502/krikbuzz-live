import { ExternalLink } from 'lucide-react'
import { Card, Loading } from './ui.jsx'
import useAsync from '../hooks/useAsync.js'
import { playerOverview } from '../services/wikipedia.js'
import { googleSearchUrl } from '../utils/players.js'

const link = 'underline hover:text-accent-text'
const external = { target: '_blank', rel: 'noreferrer' }

export function GoogleSearchLink({ name }) {
  return (
    <a href={googleSearchUrl(name)} {...external}
      className="kb-card inline-flex items-center gap-2 bg-raised px-4 py-2 text-sm font-semibold text-soft ring-1 ring-line-strong hover:bg-raised-2">
      Search on Google <ExternalLink className="h-4 w-4" aria-hidden="true" />
    </a>
  )
}

/** Who the player is: a short introduction and a freely licensed photo from Wikipedia, with their credits. */
export default function PlayerOverview({ player }) {
  const { data, loading, error } = useAsync(() => playerOverview(player.cricinfoId), [player.cricinfoId])
  return (
    <Card title="Overview">
      {loading ? <Loading label="Loading from Wikipedia…" /> : data ? (
        <div className="flex flex-col gap-4 sm:flex-row">
          {data.photo && (
            <figure className="w-36 shrink-0">
              <img src={data.photo.src} alt={player.fullName} className="w-full rounded-lg bg-raised" />
              <figcaption className="mt-1 break-words text-xs text-faint">
                <a href={data.photo.pageUrl} {...external} className={link}>Photo</a>: {data.photo.author},{' '}
                {data.photo.licenceUrl
                  ? <a href={data.photo.licenceUrl} {...external} className={link}>{data.photo.licence}</a> : data.photo.licence}
              </figcaption>
            </figure>
          )}
          <div className="min-w-0 space-y-2">
            <p>{data.intro}</p>
            <p className="text-xs text-faint">
              From the Wikipedia article <a href={data.url} {...external} className={link}>{data.title}</a>, shortened, under{' '}
              <a href="https://creativecommons.org/licenses/by-sa/4.0/" {...external} className={link}>CC BY-SA 4.0</a>
            </p>
          </div>
        </div>
      ) : (
        <p className="text-sm text-muted">
          {error ? 'Wikipedia could not be reached. Try again later.' : 'Wikipedia has no article linked to this player.'}
        </p>
      )}
      <div className="mt-4"><GoogleSearchLink name={player.fullName} /></div>
    </Card>
  )
}
