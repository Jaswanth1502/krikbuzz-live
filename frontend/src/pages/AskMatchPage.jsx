import { useEffect, useRef, useState } from 'react'
import { Send } from 'lucide-react'
import LoginLink from '../components/LoginLink.jsx'
import { Button, Card, ErrorState, inputClass } from '../components/ui.jsx'
import { useMatch } from '../context/MatchContext.jsx'
import { aiApi } from '../services/api.js'
import { errorMessage } from '../services/apiClient.js'
import { useAuthStore } from '../store/authStore.js'

const BEFORE = ['When and where is this match?', 'Which series is this match part of?']
const AFTER = ['Who won and by how much?', 'Summarise this match', 'Who scored the most runs?']
const DURING = ['Who has bowled best so far?', 'What does the chasing side need?', 'Summarise the last few overs']

export default function AskMatchPage() {
  const { match } = useMatch()
  const suggestions = match.status === 'SCHEDULED' ? BEFORE : match.status === 'COMPLETED' ? AFTER : DURING
  const user = useAuthStore((s) => s.user)
  const [status, setStatus] = useState(null)
  const [question, setQuestion] = useState('')
  const [log, setLog] = useState([])
  const [busy, setBusy] = useState(false)
  const box = useRef(null)

  useEffect(() => { aiApi.status().then(setStatus).catch(() => setStatus({ configured: false })) }, [])
  // scroll the message box itself, never the page
  useEffect(() => { if (box.current) box.current.scrollTop = box.current.scrollHeight }, [log])

  const ask = async (q) => {
    const text = (q ?? question).trim()
    if (!text) return
    setBusy(true)
    setQuestion('')
    setLog((l) => [...l, { role: 'you', text }])
    try {
      const a = await aiApi.ask(match.id, text)
      setLog((l) => [...l, { role: 'ai', text: a.answer, meta: a.simulated ? 'Simulated demo match' : null }])
    } catch (e) {
      setLog((l) => [...l, { role: 'error', text: errorMessage(e) }])
    } finally {
      setBusy(false)
    }
  }

  if (!user) return <Card title="Ask the Match"><p className="text-sm text-soft"><LoginLink /> to ask questions about this match.</p></Card>

  return (
    <Card title="Ask the Match">
      {status && !status.configured && <ErrorState message="AI answers are not available right now." />}
      <p className="mb-3 text-sm text-muted">Answers use only the stored data for this match. If something isn't in the data, the assistant will say so.</p>
      <div ref={box} className="max-h-[28rem] space-y-3 overflow-y-auto" aria-live="polite">
        {log.map((m, i) => (
          <div key={i} className={m.role === 'you' ? 'ml-auto max-w-[80%] rounded-lg bg-raised px-3 py-2 text-sm' : m.role === 'error' ? '' : 'max-w-[85%] rounded-lg bg-raised px-3 py-2 text-sm'}>
            {m.role === 'error' ? <ErrorState message={m.text} /> : <p className="whitespace-pre-line">{m.text}</p>}
            {m.meta && <p className="mt-1 text-xs text-faint">{m.meta}</p>}
          </div>
        ))}
        {busy && <p className="text-sm text-muted">Thinking…</p>}
      </div>
      {!log.length && (
        <div className="mb-3 flex flex-wrap gap-2">
          {suggestions.map((s) => <button key={s} type="button" onClick={() => ask(s)} disabled={busy || status?.configured === false} className="rounded-full bg-raised px-3 py-1 text-xs text-soft ring-1 ring-line-strong hover:text-ink disabled:opacity-50">{s}</button>)}
        </div>
      )}
      <form className="mt-3 flex gap-2" onSubmit={(e) => { e.preventDefault(); ask() }}>
        <input aria-label="Your question" className={inputClass} value={question} maxLength={500} onChange={(e) => setQuestion(e.target.value)} placeholder="Ask about this match…" />
        <Button type="submit" disabled={busy || !question.trim() || status?.configured === false} aria-label="Ask"><Send className="h-4 w-4" /></Button>
      </form>
    </Card>
  )
}
