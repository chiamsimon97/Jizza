import { useEffect, useState } from 'react'

/** Whether the window is wide enough to edit a blueprint (tablet width and up); below it the route, checks and versions are read-only. */
export function useWideScreen(min = 768): boolean {
  const query = `(min-width: ${min}px)`
  const [wide, setWide] = useState(() => (typeof window.matchMedia === 'function' ? window.matchMedia(query).matches : true))
  useEffect(() => {
    if (typeof window.matchMedia !== 'function') return
    const mq = window.matchMedia(query)
    const on = () => setWide(mq.matches)
    on()
    mq.addEventListener?.('change', on)
    return () => mq.removeEventListener?.('change', on)
  }, [query])
  return wide
}
