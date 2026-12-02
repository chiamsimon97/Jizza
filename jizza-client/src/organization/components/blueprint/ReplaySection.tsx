import { useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { History } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { Button } from '@/components/ui/Button'
import { hoursText, replayRows, replaySummary } from '@/organization/model/replay'
import type { ReplayJob, ReplayResult } from '@/organization/panelTypes'
import { errorText } from '@/organization/useOrgActions'
import { SectionCard } from '../job/parts'

function JobComparison({ job }: { job: ReplayJob }) {
  const rows = replayRows(job)
  return (
    <details className="rounded-lg border border-gray-200 dark:border-gray-800">
      <summary className="flex cursor-pointer flex-wrap items-center gap-2 px-3 py-2 text-sm">
        <span className="font-mono font-semibold text-gray-700 dark:text-gray-300">{job.number}</span>
        <span className="text-gray-900 dark:text-gray-100">{job.title}</span>
        {job.differs
          ? <span className="rounded-full bg-amber-100 px-2 py-0.5 text-xs font-medium text-amber-800 dark:bg-amber-900/30 dark:text-amber-300">Would go differently</span>
          : <span className="rounded-full bg-green-100 px-2 py-0.5 text-xs font-medium text-green-800 dark:bg-green-900/30 dark:text-green-300">Same route and holders</span>}
      </summary>
      <div className="overflow-x-auto border-t border-gray-100 px-3 py-2 dark:border-gray-800">
        {job.differences.length > 0 && (
          <ul className="mb-2 list-disc pl-5 text-sm text-gray-700 dark:text-gray-300">{job.differences.map((d, i) => <li key={i}>{d}</li>)}</ul>
        )}
        {rows.length > 0 && (
          <table className="w-full min-w-[28rem] text-left text-sm">
            <caption className="sr-only">What really happened beside what the draft would do, for each stage of {job.number}</caption>
            <thead className="text-xs text-gray-500 dark:text-gray-400">
              <tr><th scope="col" className="py-1 pr-3 font-medium">Stage</th><th scope="col" className="py-1 pr-3 font-medium">What happened</th><th scope="col" className="py-1 font-medium">With this draft</th></tr>
            </thead>
            <tbody>
              {rows.map(r => (
                <tr key={r.stage} className={`border-t border-gray-100 dark:border-gray-800 ${r.changed ? 'bg-amber-50/60 dark:bg-amber-900/10' : ''}`}>
                  <th scope="row" className="py-1.5 pr-3 font-medium text-gray-900 dark:text-gray-100">{r.stage}</th>
                  <td className="py-1.5 pr-3 text-gray-700 dark:text-gray-300">{r.then ? <>{r.then.who ?? 'the queue'} <span className="text-xs text-gray-500 dark:text-gray-400">took {hoursText(r.then.hours)}</span></> : 'Not on the route'}</td>
                  <td className="py-1.5 text-gray-700 dark:text-gray-300">{r.now ? <>{r.now.who ?? 'the queue'} <span className="text-xs text-gray-500 dark:text-gray-400">clock allows {hoursText(r.now.hours)}</span></> : 'No longer reached'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
    </details>
  )
}

/**
 * Replay (spec 5.10, 7.7): the draft over the start values of the last finished jobs of this blueprint, beside what really
 * happened: who would have got each stage and the time its clock allows. It uses today's seats, and it writes and sends nothing. Confidential
 * jobs are left out unless the person is on them.
 */
export function ReplaySection({ blueprintId, beforeRun, version }: { blueprintId: string; beforeRun?: () => Promise<boolean>; version: unknown }) {
  const [result, setResult] = useState<ReplayResult | null>(null)
  const [ranOn, setRanOn] = useState<unknown>(null)
  const [blocked, setBlocked] = useState('')
  const run = useMutation({ mutationFn: () => organizationApi.replay(blueprintId) })

  const start = async () => {
    setBlocked('')
    if (beforeRun && !(await beforeRun())) { setBlocked('The draft could not be saved, so it was not replayed. Fix that and try again.'); return }
    run.mutate(undefined, { onSuccess: r => { setResult(r); setRanOn(version) } })
  }
  const stale = result !== null && ranOn !== version

  return (
    <SectionCard title="Replay on recent jobs" hint="See this draft against what really happened. Nothing is saved or sent.">
      <div className="space-y-3">
        <Button size="sm" variant="secondary" loading={run.isPending} onClick={() => void start()}><History className="h-4 w-4" />Replay the last 30 jobs</Button>
        {blocked && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{blocked}</p>}
        {run.isError && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{errorText(run.error)}</p>}
        {result && (
          <div className="space-y-2" aria-live="polite">
            {stale && <p role="note" className="text-xs text-amber-700 dark:text-amber-300">The route has changed since this replay. Replay again to see the new draft.</p>}
            <p className="text-sm font-medium text-gray-900 dark:text-gray-100">{replaySummary(result.differing, result.jobs)}</p>
            {result.notes.map((n, i) => <p key={i} className="text-xs text-gray-500 dark:text-gray-400">{n}</p>)}
            <div className="space-y-1.5">{result.items.map(j => <JobComparison key={j.jobId} job={j} />)}</div>
          </div>
        )}
      </div>
    </SectionCard>
  )
}
