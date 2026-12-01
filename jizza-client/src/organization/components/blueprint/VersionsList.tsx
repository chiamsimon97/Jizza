import { useQuery } from '@tanstack/react-query'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { Spinner } from '@/components/ui/Spinner'
import { Button } from '@/components/ui/Button'
import type { BlueprintVersion } from '@/organization/blueprintTypes'
import { problemsOf, warningsOf } from '@/organization/model/checks'
import { orgKeys } from '@/organization/queryKeys'

const when = (iso: string | null) => (iso ? new Date(iso).toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' }) : '')

/** The state of a version in words: the draft, the one in use, or an older one. */
export function versionState(v: BlueprintVersion, current: number | null): 'Draft' | 'Published, in use' | 'Older' {
  if (!v.publishedAt) return 'Draft'
  return v.version === current ? 'Published, in use' : 'Older'
}

/**
 * The versions of a blueprint, newest first. A job keeps the version it started on; a job posted after
 * a version is published runs on that one. The server counts the open jobs on each published version, and tells
 * only people who may change the blueprint; for anyone else the column is left out.
 */
export function VersionsList({ versions, current }: { versions: BlueprintVersion[]; current: number | null }) {
  const rows = [...versions].sort((a, b) => b.version - a.version)
  const showRunning = rows.some(v => v.runningJobs != null)
  return (
    <div className="overflow-x-auto">
      <table className="w-full text-left text-sm">
        <caption className="sr-only">Versions of this blueprint</caption>
        <thead>
          <tr className="text-xs text-gray-500 dark:text-gray-400">
            <th scope="col" className="py-1 pr-3 font-medium">Version</th>
            <th scope="col" className="py-1 pr-3 font-medium">State</th>
            <th scope="col" className="py-1 pr-3 font-medium">Published</th>
            {showRunning && <th scope="col" className="py-1 pr-3 font-medium">Running jobs on it</th>}
            <th scope="col" className="py-1 font-medium">Warnings when published</th>
          </tr>
        </thead>
        <tbody>
          {rows.map(v => {
            const state = versionState(v, current)
            const warnings = warningsOf(problemsOf(v.checkReport)).length
            return (
              <tr key={v.version} className="border-t border-gray-100 dark:border-gray-800">
                <th scope="row" className="py-1.5 pr-3 font-mono font-normal">v{v.version}</th>
                <td className="py-1.5 pr-3">
                  <span className={`inline-flex rounded-full px-2 py-0.5 text-xs font-medium ring-1 ring-inset ${
                    state === 'Published, in use' ? 'bg-green-100 text-green-700 ring-green-500/20 dark:bg-green-900/30 dark:text-green-400'
                    : state === 'Draft' ? 'bg-gray-100 text-gray-700 ring-gray-500/20 dark:bg-gray-800 dark:text-gray-300'
                    : 'bg-white text-gray-500 ring-gray-300 dark:bg-gray-900 dark:text-gray-400 dark:ring-gray-700'}`}>{state}</span>
                </td>
                <td className="py-1.5 pr-3 text-gray-600 dark:text-gray-400">
                  {v.publishedAt ? `${when(v.publishedAt)}${v.publishedByName ? `, by ${v.publishedByName}` : ''}` : 'Not yet'}
                </td>
                {showRunning && <td className="py-1.5 pr-3 font-mono">{v.publishedAt ? (v.runningJobs ?? 0) : '–'}</td>}
                <td className="py-1.5 font-mono">{v.publishedAt ? warnings : '–'}</td>
              </tr>
            )
          })}
        </tbody>
      </table>
    </div>
  )
}

/** The versions card of a blueprint: it asks for the list itself, with a loading line and a retry. */
export function VersionsCard({ id, current }: { id: string; current: number | null }) {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const q = useQuery({ queryKey: orgKeys.versions(ws, id), queryFn: () => organizationApi.blueprintVersions(id), retry: false })
  return (
    <section aria-label="Versions" className="rounded-xl border border-gray-200 bg-white p-4 dark:border-gray-800 dark:bg-gray-900">
      <h2 className="font-semibold text-gray-900 dark:text-gray-100">Versions</h2>
      <p className="mb-2 text-sm text-gray-500 dark:text-gray-400">Running jobs stay on the version they started on. A job posted after a version is published runs on it.</p>
      {q.isPending && <div role="status" className="py-4"><Spinner /><span className="sr-only">Loading versions</span></div>}
      {q.isError && (
        <div role="alert" className="flex items-center gap-2 text-sm text-red-600 dark:text-red-400">
          Couldn’t load the versions.
          <Button size="sm" variant="secondary" onClick={() => void q.refetch()}>Try again</Button>
        </div>
      )}
      {q.data && (q.data.length ? <VersionsList versions={q.data} current={current} /> : <p className="text-sm text-gray-500 dark:text-gray-400">No versions yet.</p>)}
    </section>
  )
}
