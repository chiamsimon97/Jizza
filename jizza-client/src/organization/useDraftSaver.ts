import { useCallback, useEffect, useRef, useState } from 'react'

export type SaveState = 'saved' | 'dirty' | 'saving' | 'error'

/**
 * Saves a working copy a moment after it stops changing, one request at a time, and again if it changed
 * while a request was out. `flush` saves now and says whether it worked (Publish calls it first). A copy
 * that is still unsaved when the screen goes is sent as it goes.
 */
export function useDraftSaver<T>({ value, initial, save, enabled = true, delay = 700 }: {
  value: T
  /** What the server holds now. */
  initial: T
  save: (value: T) => Promise<unknown>
  enabled?: boolean
  delay?: number
}) {
  const latest = useRef(value)
  latest.current = value
  const saved = useRef(initial)
  const saveRef = useRef(save)
  saveRef.current = save
  const timer = useRef<number>()
  const running = useRef<Promise<boolean> | null>(null)
  const [state, setState] = useState<SaveState>('saved')
  const [error, setError] = useState<unknown>(null)

  const run = useCallback(async (): Promise<boolean> => {
    window.clearTimeout(timer.current)
    while (latest.current !== saved.current) {
      const v = latest.current
      setState('saving')
      try {
        await saveRef.current(v)
        saved.current = v
      } catch (e) {
        setError(e)
        setState('error')
        return false
      }
    }
    setError(null)
    setState('saved')
    return true
  }, [])

  const flush = useCallback((): Promise<boolean> => {
    if (running.current) return running.current
    const p = run().finally(() => { running.current = null })
    running.current = p
    return p
  }, [run])

  useEffect(() => {
    if (!enabled || value === saved.current) return
    setState(s => (s === 'saving' ? s : 'dirty'))
    window.clearTimeout(timer.current)
    timer.current = window.setTimeout(() => { void flush() }, delay)
    return () => window.clearTimeout(timer.current)
  }, [value, enabled, delay, flush])

  useEffect(() => () => {
    window.clearTimeout(timer.current)
    if (latest.current !== saved.current) void flush()
  }, [flush])

  return { state, error, flush }
}
