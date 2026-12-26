import { useEffect, useRef, useState } from 'react'
import { ExternalLink, Pencil, Tv, VideoOff } from 'lucide-react'
import { Button, Field, inputClass } from './ui.jsx'
import useAsync from '../hooks/useAsync.js'
import { adminApi, matchApi } from '../services/api.js'
import { errorMessage } from '../services/apiClient.js'
import { isAdmin, useAuthStore } from '../store/authStore.js'

/** Plays an HLS playlist: natively where the browser can (Safari, iOS), otherwise through hls.js. */
function HlsVideo({ src, title }) {
  const ref = useRef(null)
  const [failed, setFailed] = useState(null)
  useEffect(() => {
    const video = ref.current
    if (!video) return undefined
    let hls
    let cancelled = false
    if (video.canPlayType('application/vnd.apple.mpegurl')) {
      video.src = src
    } else {
      import('hls.js').then(({ default: Hls }) => {
        if (cancelled) return
        if (!Hls.isSupported()) { setFailed('This browser cannot play live streams.'); return }
        hls = new Hls({ lowLatencyMode: true })
        hls.on(Hls.Events.ERROR, (_e, data) => { if (data.fatal) setFailed('The stream is not reachable right now.') })
        hls.loadSource(src)
        hls.attachMedia(video)
      })
    }
    return () => { cancelled = true; hls?.destroy() }
  }, [src])
  return (
    <>
      <video ref={ref} title={title} controls playsInline muted autoPlay className="absolute inset-0 h-full w-full bg-black" />
      {failed && <div className="absolute inset-0 grid place-items-center bg-black/80 p-4 text-center text-sm text-white">{failed}</div>}
    </>
  )
}

function EditButton({ onClick, children }) {
  return (
    <button type="button" onClick={onClick} className="flex items-center gap-1 text-xs text-muted hover:text-ink">
      <Pencil className="h-3 w-3" aria-hidden="true" />{children}
    </button>
  )
}

/** Admin form: attach a stream the operator is allowed to show. */
function StreamForm({ matchId, current, onSaved, onCancel }) {
  const [url, setUrl] = useState('')
  const [attribution, setAttribution] = useState(current?.attribution ?? '')
  const [rights, setRights] = useState(false)
  const [msg, setMsg] = useState(null)
  const [busy, setBusy] = useState(false)

  const save = async (e) => {
    e.preventDefault()
    setBusy(true)
    setMsg(null)
    try {
      await adminApi.attachVideo(matchId, { url: url.trim(), attribution: attribution.trim(), rightsConfirmed: rights })
      await onSaved()
    } catch (err) {
      setMsg(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }
  const remove = async () => {
    setBusy(true)
    try {
      await adminApi.removeVideo(matchId)
      await onSaved()
    } catch (err) {
      setMsg(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <form onSubmit={save} className="space-y-3 text-sm">
      <Field label="Stream link" hint="A YouTube video or live link, or an https HLS playlist (.m3u8) from your rights holder.">
        <input className={inputClass} value={url} onChange={(e) => setUrl(e.target.value)} placeholder="https://www.youtube.com/live/…" required />
      </Field>
      <Field label="Shown as" hint="Who provides the stream, e.g. the club's channel or the broadcaster.">
        <input className={inputClass} value={attribution} onChange={(e) => setAttribution(e.target.value)} maxLength={200} required />
      </Field>
      <label className="flex items-start gap-2">
        <input type="checkbox" className="mt-1" checked={rights} onChange={(e) => setRights(e.target.checked)} />
        <span>I confirm we have the right to show this stream on Krikbuzz Live.</span>
      </label>
      {msg && <p role="alert" className="text-danger">{msg}</p>}
      <div className="flex flex-wrap gap-2">
        <Button type="submit" disabled={busy || !rights}>Save stream</Button>
        {current && <Button variant="danger" onClick={remove} disabled={busy}>Remove stream</Button>}
        {onCancel && <Button variant="ghost" onClick={onCancel} disabled={busy}>Cancel</Button>}
      </div>
    </form>
  )
}

/** Admin form: the official broadcaster page, shared by every match of the series. */
function WatchLinkForm({ match, current, onSaved }) {
  const [url, setUrl] = useState(current?.url ?? '')
  const [msg, setMsg] = useState(null)
  const [busy, setBusy] = useState(false)
  const run = async (call) => {
    setBusy(true)
    setMsg(null)
    try {
      await call()
      await onSaved()
    } catch (err) {
      setMsg(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }
  if (!match.tournament) return null
  return (
    <form onSubmit={(e) => { e.preventDefault(); run(() => adminApi.saveWatchLink(match.id, url.trim())) }}
      className="mt-5 space-y-3 border-t border-line pt-4 text-sm">
      <Field label="Official broadcaster link" hint={`Shows a "Watch live" button on every ${match.tournament.name} match. JioHotstar, FanCode, Sony LIV or Prime Video links only.`}>
        <input className={inputClass} value={url} onChange={(e) => setUrl(e.target.value)} placeholder="https://www.hotstar.com/…" required />
      </Field>
      {msg && <p role="alert" className="text-danger">{msg}</p>}
      <div className="flex flex-wrap gap-2">
        <Button type="submit" disabled={busy}>Save link</Button>
        {current && <Button variant="danger" onClick={() => run(() => adminApi.removeWatchLink(match.id))} disabled={busy}>Remove link</Button>}
      </div>
    </form>
  )
}

/**
 * Live video for a match. Plays only a stream an admin attached after confirming the right to show it;
 * otherwise says so. Admins can add, change or remove the stream here.
 */
export default function VideoPlayer({ match }) {
  const video = useAsync(() => matchApi.video(match.id), [match.id])
  const user = useAuthStore((s) => s.user)
  const admin = isAdmin(user)
  const [editing, setEditing] = useState(false)
  const stream = video.data?.available ? video.data.stream : null
  const saved = async () => { setEditing(false); await video.reload() }

  if (video.loading && !video.data) return <div className="kb-card aspect-video animate-pulse bg-raised ring-1 ring-line" aria-label="Loading video" />

  if (editing) {
    return (
      <section className="kb-card bg-panel p-4 ring-1 ring-line">
        <h2 className="kb-display mb-3 text-sm tracking-wider text-muted">Live video</h2>
        <StreamForm matchId={match.id} current={stream} onSaved={saved} onCancel={() => setEditing(false)} />
        <WatchLinkForm match={match} current={video.data?.officialLink} onSaved={saved} />
      </section>
    )
  }

  const over = match.status === 'COMPLETED' || match.status === 'ABANDONED'
  const official = over ? null : video.data?.officialLink
  const live = match.status === 'SCHEDULED' ? '' : 'live '
  if (!stream && official) {
    return (
      <div className="space-y-2">
      <section className="kb-card relative grid min-h-52 place-items-center overflow-hidden bg-[#10241b] p-4 text-center text-white ring-1 ring-line sm:aspect-video sm:min-h-0">
        <svg viewBox="0 0 160 90" preserveAspectRatio="xMidYMid slice" className="absolute inset-0 h-full w-full" aria-hidden="true">
          <ellipse cx="80" cy="45" rx="76" ry="41" fill="#173528" />
          <ellipse cx="80" cy="45" rx="44" ry="25" fill="none" stroke="#2c5542" strokeWidth=".5" strokeDasharray="2 1.5" />
        </svg>
        <div className="relative flex max-w-md flex-col items-center gap-3">
          <Tv className="hidden h-9 w-9 sm:block" aria-hidden="true" />
          <p className="hidden text-xl font-bold sm:block">Watch this match on {official.name}</p>
          <a href={official.url} target="_blank" rel="noopener"
            className="kb-card inline-flex items-center gap-2 bg-live px-5 py-3 font-bold text-on-live hover:opacity-90">
            Watch {live}on {official.name}<ExternalLink className="h-4 w-4" aria-hidden="true" />
          </a>
          <p className="text-sm text-white/80">Opens the official stream. {official.name} may ask you to sign in or pay. Keep this page open to chat with other fans.</p>
        </div>
      </section>
      {admin && <EditButton onClick={() => setEditing(true)}>Add video or change link</EditButton>}
      </div>
    )
  }

  if (!stream) {
    return (
      <section className="kb-card flex flex-wrap items-center gap-3 bg-panel px-4 py-3 text-sm text-muted ring-1 ring-line">
        <VideoOff className="h-5 w-5 shrink-0" aria-hidden="true" />
        <span className="flex-1">{video.data?.message || video.error || 'No live video for this match.'}</span>
        {admin && <Button variant="ghost" onClick={() => setEditing(true)}>Add live video</Button>}
      </section>
    )
  }

  const title = `${match.homeTeam.name} vs ${match.awayTeam.name} live video`
  return (
    <section className="space-y-2">
      <div className="kb-card relative aspect-video overflow-hidden bg-black ring-1 ring-line">
        {stream.kind === 'YOUTUBE' ? (
          <iframe src={stream.embedUrl} title={title} className="absolute inset-0 h-full w-full"
            allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share"
            referrerPolicy="strict-origin-when-cross-origin" allowFullScreen />
        ) : (
          <HlsVideo src={stream.embedUrl} title={title} />
        )}
      </div>
      {/* Below the player, never on top of it: YouTube does not allow anything over its embedded player. */}
      <div className="flex flex-wrap items-center gap-2 text-xs text-muted">
        <span>Video: <span className="font-semibold text-soft">{stream.attribution}</span></span>
      </div>
      {admin && (
        <EditButton onClick={() => setEditing(true)}>Change or remove stream</EditButton>
      )}
    </section>
  )
}
