import { useEffect, useRef, useState } from 'react'
import { Send } from 'lucide-react'
import LoginLink from './LoginLink.jsx'
import { Button, EmptyState, ErrorState, Loading, inputClass } from './ui.jsx'
import { chatApi } from '../services/api.js'
import { errorMessage } from '../services/apiClient.js'
import { subscribe } from '../services/liveSocket.js'
import { useAuthStore } from '../store/authStore.js'

/** Live fan chat for one match. With `fill` it stretches to its container, for use beside the video. */
export default function FanChat({ match, fill = false }) {
  const user = useAuthStore((s) => s.user)
  const [messages, setMessages] = useState(null) // oldest first
  const [error, setError] = useState(null)
  const [text, setText] = useState('')
  const [notice, setNotice] = useState(null)
  const [busy, setBusy] = useState(false)
  const box = useRef(null)
  const atEnd = useRef(true)

  useEffect(() => {
    let cancelled = false
    const load = () => chatApi.history(match.id)
      .then((h) => { if (!cancelled) { setMessages(h.slice().reverse()); setError(null) } })
      .catch((e) => !cancelled && setError(errorMessage(e)))
    load()
    const unsub = subscribe(`/topic/matches/${match.id}/chat`, (ev) => {
      if (ev.kind === 'MESSAGE') setMessages((m) => (m && !m.some((x) => x.id === ev.message.id) ? [...m, ev.message] : m))
      if (ev.kind === 'REMOVED') setMessages((m) => m?.filter((x) => x.id !== ev.removedId))
    }, load)
    return () => {
      cancelled = true
      unsub()
    }
  }, [match.id])

  // follow new messages by scrolling the box itself, never the page, unless the fan has scrolled up to read
  useEffect(() => { if (box.current && atEnd.current) box.current.scrollTop = box.current.scrollHeight }, [messages])
  const onScroll = (e) => {
    const { scrollHeight, scrollTop, clientHeight } = e.currentTarget
    atEnd.current = scrollHeight - scrollTop - clientHeight < 60
  }

  const send = async (e) => {
    e.preventDefault()
    if (!text.trim()) return
    setBusy(true)
    setNotice(null)
    try {
      const m = await chatApi.send(match.id, text)
      setText('')
      atEnd.current = true
      if (m.status === 'FLAGGED') setNotice({ ok: true, text: 'Your message is waiting for a moderator to review it.' })
      else setMessages((list) => (list && !list.some((x) => x.id === m.id) ? [...list, m] : list))
    } catch (err) {
      setNotice({ ok: false, text: errorMessage(err) })
    } finally {
      setBusy(false)
    }
  }

  return (
    <section className={`kb-card bg-panel ring-1 ring-line ${fill ? 'flex h-full min-h-0 flex-col' : ''}`}>
      <header className="flex items-center justify-between gap-3 border-b border-line-strong px-4 py-3">
        <h2 className="kb-display text-sm tracking-wider text-muted">Fan chat</h2>
        <span className="text-xs text-muted">{match.homeTeam.shortName} vs {match.awayTeam.shortName} fans</span>
      </header>
      <div className={fill ? 'flex min-h-0 flex-1 flex-col p-3' : 'p-4'}>
        {error && <ErrorState message={error} />}
        {!messages && !error && <Loading />}
        {messages && (
          <div ref={box} onScroll={onScroll} className={`space-y-3 overflow-y-auto pr-1 ${fill ? 'min-h-0 flex-1' : 'h-[26rem]'}`} aria-live="polite">
            {messages.length === 0 && <EmptyState>No messages yet. Start the conversation!</EmptyState>}
            {messages.map((m) => {
              const mine = m.userId === user?.id
              const who = m.displayName || m.username
              return (
                <div key={m.id} className={`flex gap-2 text-sm ${mine ? 'flex-row-reverse' : ''}`}>
                  {!mine && (
                    <span className="mt-0.5 grid h-7 w-7 shrink-0 place-items-center rounded-full bg-raised-2 text-xs font-bold text-soft" aria-hidden="true">
                      {who.slice(0, 1).toUpperCase()}
                    </span>
                  )}
                  <div className={`min-w-0 max-w-[85%] ${mine ? 'text-right' : ''}`}>
                    <div className="text-xs text-muted">
                      <span className="font-semibold text-soft">{mine ? 'You' : who}</span> · {new Date(m.createdAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}
                    </div>
                    <p className={`mt-0.5 inline-block max-w-full rounded-lg text-left [overflow-wrap:anywhere] px-3 py-1.5 ${mine ? 'bg-accent text-on-accent' : 'bg-raised'}`}>{m.content}</p>
                  </div>
                </div>
              )
            })}
          </div>
        )}
        {user ? (
          <form onSubmit={send} className="mt-3 flex gap-2">
            <input aria-label="Message" className={inputClass} value={text} maxLength={500} onChange={(e) => setText(e.target.value)} placeholder="Say something about the match…" />
            <Button type="submit" disabled={busy || !text.trim()} aria-label="Send"><Send className="h-4 w-4" /></Button>
          </form>
        ) : <p className="mt-3 text-sm text-soft"><LoginLink /> to chat. Links are not allowed; keep it friendly.</p>}
        {notice && <p className={`mt-2 text-sm ${notice.ok ? 'text-warn' : 'text-danger'}`}>{notice.text}</p>}
      </div>
    </section>
  )
}
