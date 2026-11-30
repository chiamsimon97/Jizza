import { useState } from 'react'
import { Info, X } from 'lucide-react'

/** The words a seated person is shown (spec 2.1). */
export const seatNoticeText = (orgName: string) =>
  `${orgName} will keep your name on the work you do here, also after you leave.`

/**
 * The notice about names. Shown to the person who seats someone, so they can say it, and to a seated
 * person on their own chart (`dismissKey` lets them put it away; it comes back for a new account).
 */
export function SeatNotice({ orgName, forOther, dismissKey }: { orgName: string; forOther?: boolean; dismissKey?: string }) {
  const [gone, setGone] = useState(() => !!dismissKey && read(dismissKey))
  if (gone) return null
  return (
    <div role="note" className="flex items-start gap-2 rounded-lg bg-brand-50 px-3 py-2 text-sm text-brand-800 dark:bg-brand-500/10 dark:text-brand-200">
      <Info className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
      <p className="min-w-0 flex-1">
        {forOther ? <>They will see this: “{seatNoticeText(orgName)}”</> : seatNoticeText(orgName)}
      </p>
      {dismissKey && (
        <button type="button" aria-label="Dismiss this notice" className="shrink-0 rounded p-0.5 hover:bg-brand-100 dark:hover:bg-brand-500/20"
          onClick={() => { write(dismissKey); setGone(true) }}>
          <X className="h-4 w-4" />
        </button>
      )}
    </div>
  )
}

function read(key: string) {
  try { return localStorage.getItem(key) === '1' } catch { return false }
}

function write(key: string) {
  try { localStorage.setItem(key, '1') } catch { /* storage may be unavailable */ }
}
