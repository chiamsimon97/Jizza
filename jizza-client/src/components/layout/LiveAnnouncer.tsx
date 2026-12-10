import { useEffect, useRef, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { notificationsApi } from '@/api/notifications'

/**
 * Tells screen readers when something new waits on the person (Blueprint 16): an approval, a question
 * or an urgent item. It shares the Inbox badge's query, so it asks the server nothing extra.
 */
export function LiveAnnouncer() {
  const { data } = useQuery({
    queryKey: ['notifications', 'summary'],
    queryFn: () => notificationsApi.summary(),
    refetchInterval: 60_000,
  })
  const last = useRef<number | null>(null)
  const [message, setMessage] = useState('')
  useEffect(() => {
    if (!data) return
    const before = last.current
    last.current = data.needsYou
    if (before === null || data.needsYou <= before) return
    const added = data.needsYou - before
    setMessage(`${added} new ${added === 1 ? 'item is' : 'items are'} waiting for you${data.urgent > 0 ? `, ${data.urgent} urgent` : ''}.`)
  }, [data])
  return <p className="sr-only" role="status" aria-live="polite">{message}</p>
}
