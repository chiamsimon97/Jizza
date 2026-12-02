import { useQuery } from '@tanstack/react-query'
import { Lock } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { LoadError } from '@/components/ui/EmptyState'
import { Spinner } from '@/components/ui/Spinner'
import { PERMISSIONS } from '@/lib/permissions'
import { askAnAdmin } from '@/organization/components/StatePanels'
import { hasActivity, medianText } from '@/organization/model/waits'
import { orgKeys } from '@/organization/queryKeys'
import { useOrgAccess } from '@/organization/useOrgAccess'

/**
 * "Where work waits" (spec 7.4, 5.11): for each stage, the open stages, the median working time of those finished in
 * the last 30 days, how many ran past their due time and how many were sent back. It is about stages, never about people: no name,
 * no score and no ranking. The server cuts it to the units the person's insight scope reaches, and leaves out a confidential job
 * for everyone who is not on it.
 */
export function WhereWorkWaits() {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const orgName = snapshot?.activeWorkspace.name ?? 'this organization'
  const access = useOrgAccess()
  const allowed = access.can(PERMISSIONS.ORG_INSIGHTS_VIEW)
  const q = useQuery({ queryKey: orgKeys.insights(ws), queryFn: organizationApi.insights, enabled: allowed, retry: false, refetchInterval: 60_000 })
  const rows = (q.data?.rows ?? []).filter(hasActivity)
  return (
    <section aria-label="Where work waits" className="mt-8">
      <h2 className="font-semibold text-gray-900 dark:text-gray-100">Where work waits</h2>
      {!access.data && access.isPending ? <Spinner /> : !allowed ? (
        <p className="mt-1 flex items-start gap-1.5 text-sm text-gray-600 dark:text-gray-400">
          <Lock className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />You can’t see where work waits. {askAnAdmin(orgName)}
        </p>
      ) : q.isError ? <LoadError what="where work waits" onRetry={() => void q.refetch()} />
        : q.isPending ? <div className="py-4" role="status"><Spinner /><span className="sr-only">Loading where work waits</span></div>
          : rows.length === 0 ? <p className="mt-1 text-sm text-gray-600 dark:text-gray-400">Nothing has waited anywhere in the last {q.data.windowDays} days.</p> : (
            <>
              <p className="mb-2 text-xs text-gray-500 dark:text-gray-400">
                Last {q.data.windowDays} days, for the units in your scope. Times are working time. Confidential jobs you are not on are left out of every count.
                This is about stages, not people.{q.data.truncated ? ' Only the most recent stages are counted.' : ''}
              </p>
              <div className="overflow-x-auto">
                <table className="w-full min-w-[34rem] text-left text-sm">
                  <caption className="sr-only">Open stages, median working time, past due and sent back, for each stage</caption>
                  <thead className="text-xs text-gray-500 dark:text-gray-400">
                    <tr>
                      <th scope="col" className="py-1 pr-3 font-medium">Stage</th><th scope="col" className="py-1 pr-3 font-medium">Blueprint</th>
                      <th scope="col" className="py-1 pr-3 font-medium">Open now</th><th scope="col" className="py-1 pr-3 font-medium">Median time</th>
                      <th scope="col" className="py-1 pr-3 font-medium">Past due</th><th scope="col" className="py-1 font-medium">Sent back</th>
                    </tr>
                  </thead>
                  <tbody>
                    {rows.map(r => (
                      <tr key={`${r.blueprintId}-${r.stageId}`} className="border-t border-gray-100 dark:border-gray-800">
                        <th scope="row" className="py-1.5 pr-3 font-medium text-gray-900 dark:text-gray-100">{r.stage}</th>
                        <td className="py-1.5 pr-3 text-gray-700 dark:text-gray-300">{r.blueprint}</td>
                        <td className="py-1.5 pr-3 font-mono">{r.open}</td>
                        <td className="py-1.5 pr-3 font-mono">{medianText(r.medianWorkingMinutes)}{r.finished > 0 && <span className="ml-1 text-xs font-sans text-gray-500 dark:text-gray-400">({r.finished} done)</span>}</td>
                        <td className="py-1.5 pr-3 font-mono">{r.pastDue}</td>
                        <td className="py-1.5 font-mono">{r.sentBack}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </>
          )}
    </section>
  )
}
