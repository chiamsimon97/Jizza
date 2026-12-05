import { useQueries, useQuery } from '@tanstack/react-query'
import { Check, XCircle, AlertTriangle } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { Spinner } from '@/components/ui/Spinner'
import type { BlueprintField, UsedBy } from '@/organization/blueprintTypes'
import { decodeGraph } from '@/organization/model/blueprint'
import { mustHandBack, stageReturns, type MustLine, type ParentUse } from '@/organization/model/contract'
import { orgKeys } from '@/organization/queryKeys'

/**
 * Where a team blueprint is used, and what it has to hand back because of that: the company stages that open it
 * (their current published versions) and what each promises to return. Reads each user blueprint for its stage.
 */
export function useTeamUses(id: string, enabled: boolean) {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const usedBy = useQuery({ queryKey: orgKeys.usedBy(ws, id), queryFn: () => organizationApi.blueprintUsedBy(id), enabled, retry: false })
  const ids = [...new Set((usedBy.data ?? []).map(u => u.blueprintId))]
  const parents = useQueries({
    queries: ids.map(pid => ({ queryKey: orgKeys.blueprint(ws, pid), queryFn: () => organizationApi.blueprint(pid), retry: false })),
  })
  const loading = (enabled && usedBy.isPending) || parents.some(p => p.isPending)
  const uses: ParentUse[] = (usedBy.data ?? []).map((u: UsedBy) => {
    const detail = parents[ids.indexOf(u.blueprintId)]?.data
    const published = detail?.published
    return {
      blueprintId: u.blueprintId, blueprintName: u.blueprintName, version: u.version, stage: u.stage,
      returns: published ? stageReturns(decodeGraph(published.graph), u.stage) : null,
    }
  })
  return { uses, loading, error: usedBy.isError, retry: () => void usedBy.refetch() }
}

export function UsedByCard({ uses, loading, error, onRetry }: { uses: ParentUse[]; loading: boolean; error: boolean; onRetry: () => void }) {
  return (
    <section aria-label="Used by" className="rounded-xl border border-gray-200 bg-white p-4 dark:border-gray-800 dark:bg-gray-900">
      <h2 className="font-semibold text-gray-900 dark:text-gray-100">Used by</h2>
      <p className="mb-2 text-sm text-gray-500 dark:text-gray-400">The steps in other blueprints that hand work to this one as a sub-job.</p>
      {loading && <div role="status"><Spinner /><span className="sr-only">Loading where this is used</span></div>}
      {error && (
        <p role="alert" className="text-sm text-red-600 dark:text-red-400">
          Couldn’t load where this is used. <button type="button" onClick={onRetry} className="underline">Try again</button>
        </p>
      )}
      {!loading && !error && uses.length === 0 && <p className="text-sm text-gray-500 dark:text-gray-400">No step opens this blueprint yet.</p>}
      {uses.length > 0 && (
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <caption className="sr-only">Where this blueprint is used</caption>
            <thead>
              <tr className="text-xs text-gray-500 dark:text-gray-400">
                <th scope="col" className="py-1 pr-3 font-medium">Blueprint</th>
                <th scope="col" className="py-1 pr-3 font-medium">Step</th>
                <th scope="col" className="py-1 font-medium">Relies on</th>
              </tr>
            </thead>
            <tbody>
              {uses.map(u => (
                <tr key={`${u.blueprintId}:${u.stage}`} className="border-t border-gray-100 dark:border-gray-800">
                  <td className="py-1.5 pr-3">{u.blueprintName} <span className="font-mono text-xs text-gray-500">v{u.version}</span></td>
                  <td className="py-1.5 pr-3">{u.stage}</td>
                  <td className="py-1.5 font-mono text-xs">{u.returns ? u.returns.map(f => f.key).join(', ') || 'nothing' : 'could not be read'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  )
}

export function MustHandBackCard({ lines, hasUses }: { lines: MustLine[]; hasUses: boolean }) {
  const broken = lines.filter(l => !l.met)
  return (
    <section aria-label="Must hand back" className="rounded-xl border border-gray-200 bg-white p-4 dark:border-gray-800 dark:bg-gray-900">
      <h2 className="font-semibold text-gray-900 dark:text-gray-100">Must hand back</h2>
      <p className="mb-2 text-sm text-gray-500 dark:text-gray-400">The contract this blueprint has to meet for the steps that open it.</p>
      {!hasUses && <p className="text-sm text-gray-500 dark:text-gray-400">Nothing is promised yet, because no step opens this blueprint.</p>}
      {broken.length > 0 && (
        <p role="alert" className="mb-2 rounded-lg bg-red-50 px-2.5 py-1.5 text-sm text-red-700 dark:bg-red-950/40 dark:text-red-300">
          <b>This draft no longer hands back {broken.length === 1 ? 'a promised field' : `${broken.length} promised fields`}.</b>{' '}
          Add {broken.length === 1 ? 'it' : 'them'} to the hand-back contract before publishing.
        </p>
      )}
      <ul className="space-y-1">
        {lines.map(l => (
          <li key={l.key} data-state={l.met ? (l.weaker ? 'weaker' : 'met') : 'broken'}
            className={`flex items-start gap-2 rounded-lg px-2.5 py-1.5 text-sm ${!l.met ? 'bg-red-50 text-red-800 dark:bg-red-950/40 dark:text-red-200' : ''}`}>
            {!l.met ? <XCircle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
              : l.weaker ? <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0 text-amber-600" aria-hidden="true" />
              : <Check className="mt-0.5 h-4 w-4 shrink-0 text-green-600" aria-hidden="true" />}
            <span>
              {l.label} <span className="font-mono text-xs text-gray-500">{l.key}</span>{!l.required && ' (optional)'}
              <span className="block text-xs">
                {!l.met ? <>Not returned by this draft. {l.by.join('; ')} needs it.</>
                  : l.weaker ? <>Returned, but optional here. {l.by.join('; ')} needs it required.</>
                  : <>Returned. Needed by {l.by.join('; ')}.</>}
              </span>
            </span>
          </li>
        ))}
      </ul>
    </section>
  )
}

/** The lines of "Must hand back" for a draft's hand-back contract. */
export const contractFor = (uses: ParentUse[], handBack: BlueprintField[]) => mustHandBack(uses, handBack)
