import { useQuery } from '@tanstack/react-query'
import { reachSummaryApi } from '@/api/orgLends'
import { ORG_MODE_MARK } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { PERMISSIONS } from '@/lib/permissions'
import { useOrgAccess } from '@/organization/useOrgAccess'

const ORDER = ['MCP connector', 'API connector', 'RPA agent']

/**
 * "How work reached apps" (Organization mode, phase 5), on the Jobs overview: from the evidence
 * members' agents leave when they hand a stage back, how many calls went through each way in (MCP
 * connector, API connector, RPA agent), the apps used most, and uses of lent apps. Counts only: no
 * job, no person. Shown to people who may see insights, while Organization mode is on.
 */
export function HowWorkReachedApps() {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const access = useOrgAccess()
  const shown = access.can(PERMISSIONS.ORG_INSIGHTS_VIEW) && access.can(ORG_MODE_MARK)
  const q = useQuery({ queryKey: ['organization', 'reach-summary', ws], queryFn: () => reachSummaryApi.get(7), enabled: shown, retry: false })
  if (!shown || !q.data) return null
  const s = q.data
  const methods = ORDER.filter(m => (s.byMethod[m] ?? 0) > 0)
  return (
    <section aria-label="How work reached apps" className="mt-8">
      <h2 className="font-semibold text-gray-900 dark:text-gray-100">How work reached apps</h2>
      <p className="mb-2 text-xs text-gray-500 dark:text-gray-400">
        Last {s.days} days, from what members' agents did for {s.jobs} {s.jobs === 1 ? 'job' : 'jobs'}. Jizza tries an MCP connector first, then an API connector, then an RPA agent.
      </p>
      {methods.length === 0 && s.lentUses === 0 ? (
        <p className="text-sm text-gray-600 dark:text-gray-400">No agent has reached an outside app for a job yet.</p>
      ) : (
        <div className="grid gap-3 sm:grid-cols-2">
          <ul className="space-y-1 text-sm">
            {methods.map(m => <li key={m}><span className="font-medium">{m}</span>: {s.byMethod[m]} {s.byMethod[m] === 1 ? 'call' : 'calls'}</li>)}
            {s.lentUses > 0 && (
              <li><span className="font-medium">Lent apps</span>: {s.lentUses} {s.lentUses === 1 ? 'use' : 'uses'}{s.lentFailures > 0 ? `, ${s.lentFailures} failed` : ''}</li>
            )}
          </ul>
          {s.apps.length > 0 && (
            <ul className="space-y-1 text-sm text-gray-700 dark:text-gray-300" aria-label="Apps used most">
              {s.apps.slice(0, 5).map(a => <li key={`${a.app}|${a.method}`}>{a.app} ({a.method}): {a.calls}</li>)}
            </ul>
          )}
        </div>
      )}
    </section>
  )
}
