import { useEffect, useRef, useState } from 'react'
import { Dialog } from './Dialog'
import { Button } from './Button'

export interface ConfirmOptions {
  /** A short heading. Without one, the message is the heading. */
  title?: string
  /** The button that goes ahead. "Continue" when not given. */
  confirmLabel?: string
  /** The button that backs out. "Cancel" when not given. */
  cancelLabel?: string
  /** Paints the confirm button red, for things that can't be undone. */
  danger?: boolean
}

interface Pending extends ConfirmOptions { message: string; resolve: (ok: boolean) => void }

let open: ((p: Pending) => void) | null = null

/**
 * Asks the person to confirm, in the app's own dialog instead of the browser's confirm box.
 *
 * Where no ConfirmHost is mounted (a component rendered on its own, as in unit tests), it falls back to
 * `window.confirm` with the same message, called synchronously, so behaviour and existing tests that
 * stub `window.confirm` stay the same.
 */
export function confirmAction(message: string, options: ConfirmOptions = {}): Promise<boolean> {
  if (!open) return Promise.resolve(window.confirm(message))
  const show = open
  return new Promise(resolve => show({ ...options, message, resolve }))
}

/** Mount once near the root of the app. It shows one confirmation at a time, in order. */
export function ConfirmHost() {
  const [queue, setQueue] = useState<Pending[]>([])
  const current = queue[0]
  const confirmRef = useRef<HTMLButtonElement>(null)

  useEffect(() => {
    open = p => setQueue(q => [...q, p])
    return () => { open = null }
  }, [])

  useEffect(() => { if (current) confirmRef.current?.focus() }, [current])

  const answer = (ok: boolean) => {
    if (!current) return
    current.resolve(ok)
    setQueue(q => q.slice(1))
  }

  if (!current) return null
  const heading = current.title ?? current.message
  return (
    <Dialog open title={heading} onClose={() => answer(false)}>
      {current.title && <p className="whitespace-pre-line text-sm text-gray-600 dark:text-gray-300">{current.message}</p>}
      <div className={`flex justify-end gap-2 ${current.title ? 'mt-5' : 'mt-1'}`}>
        <Button variant="ghost" onClick={() => answer(false)}>{current.cancelLabel ?? 'Cancel'}</Button>
        <Button ref={confirmRef} variant={current.danger ? 'danger' : 'primary'} onClick={() => answer(true)}>
          {current.confirmLabel ?? 'Continue'}
        </Button>
      </div>
    </Dialog>
  )
}
