import { AlertTriangle, CheckCircle2 } from 'lucide-react'
import type { HealthWarning } from '@/organization/blueprintTypes'
import { healthTitle } from '@/organization/model/dryrun'

/**
 * The health check (spec 7.7): what may go wrong when jobs run on this route, under the check strip. These are
 * warnings, never errors: they say "Warning" in words with an icon and never stop a publish.
 */
export function HealthWarnings({ warnings, loading, error, onRetry, fromPublish }: {
  warnings: HealthWarning[] | undefined
  loading?: boolean
  error?: boolean
  onRetry?: () => void
  /** The list came back with a publish: say so. */
  fromPublish?: boolean
}) {
  return (
    <section aria-label="Health check" className="rounded-xl border border-gray-200 bg-white p-4 dark:border-gray-800 dark:bg-gray-900">
      <h2 className="font-semibold text-gray-900 dark:text-gray-100">Health check</h2>
      <p className="mb-2 text-sm text-gray-600 dark:text-gray-400">
        {fromPublish ? 'Published. These warnings are about running jobs; they did not stop the publish.'
          : 'What may go wrong when jobs run on this route. Warnings never stop you from publishing.'}
      </p>
      {error && (
        <p role="status" className="text-sm text-red-700 dark:text-red-400">
          Couldn’t run the health check. {onRetry && <button type="button" onClick={onRetry} className="underline">Try again</button>}
        </p>
      )}
      {loading && !warnings && !error && <p role="status" className="text-sm text-gray-600 dark:text-gray-400">Checking…</p>}
      {warnings && warnings.length === 0 && (
        <p className="flex items-start gap-2 text-sm text-green-800 dark:text-green-400">
          <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
          <span>No warnings. Every stage has someone to go to.</span>
        </p>
      )}
      {warnings && warnings.length > 0 && (
        <ul className="space-y-1.5" aria-label="Health warnings">
          {warnings.map((w, i) => (
            <li key={`${w.code}-${w.stage ?? ''}-${i}`} data-code={w.code}
              className="flex items-start gap-2 rounded-lg bg-amber-50 px-2.5 py-2 text-sm text-amber-900 dark:bg-amber-950/30 dark:text-amber-200">
              <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
              <div className="min-w-0 flex-1">
                <p><b>Warning.</b> {healthTitle(w)}.</p>
                <p className="mt-0.5 text-xs">{w.message}</p>
                {w.stage && <p className="mt-0.5 text-xs opacity-80">Stage: <b>{w.stage}</b></p>}
              </div>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}
