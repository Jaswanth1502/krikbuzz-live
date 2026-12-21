import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { Send } from 'lucide-react'
import { Button, Card, EmptyState, ErrorState, Loading, inputClass } from '../components/ui.jsx'
import { useMatch } from '../context/MatchContext.jsx'
import { chatApi } from '../services/api.js'
import { errorMessage } from '../services/apiClient.js'
import { subscribe } from '../services/liveSocket.js'
import { useAuthStore } from '../store/authStore.js'

export default function FanChatPage() {
  const { match } = useMatch()
  const user = useAuthStore((s) => s.user)
  const [messages, setMessages] = useState(null) // oldest first
  const [error, setError] = useState(null)
  const [text, setText] = useState('')
  const [notice, setNotice] = useState(null)
  const [busy, setBusy] = useState(false)
  const box = useRef(null)

  useEffect(() => {
    let cancelled = false
    const load = () => chatApi.history(match.id)
      .then((h) => !cancelled && setMessages(h.slice().reverse()))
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

  // scroll the message box itself, never the page
  useEffect(() => { if (box.current) box.current.scrollTop = box.current.scrollHeight }, [messages])

  const send = async (e) => {
    e.preventDefault()
    if (!text.trim()) return
    setBusy(true)
    setNotice(null)
    try {
      const m = await chatApi.send(match.id, text)
      setText('')
      if (m.status === 'FLAGGED') setNotice({ ok: true, text: 'Your message is waiting for a moderator to review it.' })
      else setMessages((list) => (list && !list.some((x) => x.id === m.id) ? [...list, m] : list))
    } catch (err) {
      setNotice({ ok: false, text: errorMessage(err) })
    } finally {
      setBusy(false)
    }
  }

  return (
    <Card title="Fan chat">
      {error && <ErrorState message={error} />}
      {!messages && !error && <Loading />}
      {messages && (
        <div ref={box} className="h-[26rem] space-y-2 overflow-y-auto pr-1" aria-live="polite">
          {messages.length === 0 && <EmptyState>No messages yet. Start the conversation!</EmptyState>}
          {messages.map((m) => (
            <div key={m.id} className={`text-sm ${m.userId === user?.id ? 'text-right' : ''}`}>
              <span className="text-xs text-gray-400">{m.displayName || m.username} · {new Date(m.createdAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}</span>
              <p className={`inline-block max-w-[85%] rounded-lg px-3 py-1.5 ${m.userId === user?.id ? 'bg-pitch-800' : 'bg-charcoal-800'} ml-2`}>{m.content}</p>
            </div>
          ))}
        </div>
      )}
      {user ? (
        <form onSubmit={send} className="mt-3 flex gap-2">
          <input aria-label="Message" className={inputClass} value={text} maxLength={500} onChange={(e) => setText(e.target.value)} placeholder="Say something about the match…" />
          <Button type="submit" disabled={busy || !text.trim()} aria-label="Send"><Send className="h-4 w-4" /></Button>
        </form>
      ) : <p className="mt-3 text-sm text-gray-300"><Link to="/login" className="text-emerald-300 underline">Log in</Link> to chat. Links are not allowed; keep it friendly.</p>}
      {notice && <p className={`mt-2 text-sm ${notice.ok ? 'text-amber-300' : 'text-red-300'}`}>{notice.text}</p>}
    </Card>
  )
}
