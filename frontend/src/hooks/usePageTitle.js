import { useEffect } from 'react'

/** Browser tab title: "India vs Sri Lanka · Krikbuzz Live". Does nothing while title is undefined. */
export default function usePageTitle(title) {
  useEffect(() => {
    if (title !== undefined) document.title = title ? `${title} · Krikbuzz Live` : 'Krikbuzz Live'
  }, [title])
}
