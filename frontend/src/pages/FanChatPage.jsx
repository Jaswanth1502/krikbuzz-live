import FanChat from '../components/FanChat.jsx'
import { useMatch } from '../context/MatchContext.jsx'

export default function FanChatPage() {
  const { match } = useMatch()
  return <FanChat match={match} />
}
