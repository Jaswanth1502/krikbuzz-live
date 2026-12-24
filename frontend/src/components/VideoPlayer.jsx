import { useEffect, useRef, useState } from 'react'
import { Pencil, VideoOff } from 'lucide-react'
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
      </section>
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
        <div className="pointer-events-none absolute left-3 top-3 flex items-center gap-2">
          {match.status === 'LIVE' && <span className="-skew-x-12 bg-live px-2 py-0.5 font-display text-sm font-extrabold italic text-on-live">● LIVE</span>}
          <span className="rounded-sm bg-black/70 px-2 py-0.5 text-xs font-semibold text-white">{stream.attribution}</span>
        </div>
      </div>
      {admin && (
        <button type="button" onClick={() => setEditing(true)} className="flex items-center gap-1 text-xs text-muted hover:text-ink">
          <Pencil className="h-3 w-3" aria-hidden="true" />Change or remove stream
        </button>
      )}
    </section>
  )
}
