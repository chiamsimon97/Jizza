import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Link, useNavigate } from 'react-router-dom'
import { Lock, Plus, Workflow } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { Button } from '@/components/ui/Button'
import { EmptyState, LoadError } from '@/components/ui/EmptyState'
import { PageHeader } from '@/components/ui/PageHeader'
import { Spinner } from '@/components/ui/Spinner'
import { PERMISSIONS } from '@/lib/permissions'
import type { BlueprintSummary } from '@/organization/blueprintTypes'
import { CreateBlueprintDialog } from '@/organization/components/blueprint/CreateBlueprintDialog'
import { askAnAdmin } from '@/organization/components/StatePanels'
import { orgKeys } from '@/organization/queryKeys'
import { useOrgAccess } from '@/organization/useOrgAccess'
import { useOrgChoices } from '@/organization/useOrgChoices'

/** The state of a blueprint in a few words. */
export function statusText(b: BlueprintSummary): string {
  if (b.status === 'archived') return 'Archived'
  if (b.currentVersion === null) return 'Draft, never published'
  return b.hasDraft ? `Published v${b.currentVersion}, draft in progress` : `Published v${b.currentVersion}`
}

/** Blueprints (spec 7.7): the routes jobs follow, company ones and teams', and where to make a new one. */
export function Blueprints() {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const orgName = snapshot?.activeWorkspace.name ?? 'this organization'
  const access = useOrgAccess()
  const navigate = useNavigate()
  const [archived, setArchived] = useState(false)
  const [creating, setCreating] = useState(false)
  const { org } = useOrgChoices()
  const list = useQuery({ queryKey: orgKeys.blueprintList(ws, archived), queryFn: () => organizationApi.blueprints(archived), retry: false })

  const canCompany = access.can(PERMISSIONS.BLUEPRINT_COMPANY_DESIGN)
  const canTeam = access.can(PERMISSIONS.BLUEPRINT_DESIGN)
  const canCreate = canCompany || canTeam

  if (list.isError) return <div className="page"><LoadError what="blueprints" onRetry={() => void list.refetch()} /></div>
  if (list.isPending) {
    return <div className="page flex justify-center py-16" role="status"><Spinner /><span className="sr-only">Loading blueprints</span></div>
  }

  const company = list.data.filter(b => b.kind !== 'team')
  const team = list.data.filter(b => b.kind === 'team')

  return (
    <div className="page">
      <PageHeader icon={Workflow} title="Blueprints" description={`The routes jobs follow at ${orgName}.`}
        actions={canCreate && <Button size="sm" onClick={() => setCreating(true)}><Plus className="h-4 w-4" />New blueprint</Button>} />

      {access.data && !canCreate && (
        <p role="note" className="mb-4 flex items-start gap-2 rounded-lg bg-gray-100 px-3 py-2 text-sm text-gray-700 dark:bg-gray-800 dark:text-gray-300">
          <Lock className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
          You can look at blueprints but not make them. {askAnAdmin(orgName)}
        </p>
      )}
      {access.isError && (
        <div role="alert" className="mb-4 flex flex-wrap items-center gap-2 rounded-lg bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950/40 dark:text-red-300">
          <p>Couldn’t read what you may do here, so no change buttons are shown.</p>
          <Button size="sm" variant="secondary" onClick={() => void access.refetch()}>Try again</Button>
        </div>
      )}

      <label className="mb-3 inline-flex items-center gap-2 text-sm text-gray-600 dark:text-gray-400">
        <input type="checkbox" className="h-4 w-4 rounded border-gray-300 text-brand-600" checked={archived} onChange={e => setArchived(e.target.checked)} />
        Show archived blueprints
      </label>

      {list.data.length === 0 ? (
        <EmptyState icon={Workflow} title="No blueprints yet"
          description={canCreate ? 'Install a template or draw the first blueprint.' : `Nothing has been drawn yet. ${askAnAdmin(orgName)}`}
          action={canCreate ? { label: 'New blueprint', onClick: () => setCreating(true) } : undefined} />
      ) : (
        <div className="space-y-6">
          <Group title="Company blueprints" rows={company} empty="No company blueprint yet." />
          <Group title="Team blueprints" rows={team} empty="No team blueprint yet. A unit’s head can make one." />
        </div>
      )}

      {creating && (
        <CreateBlueprintDialog org={org} canCompany={canCompany} canTeam={canTeam} onClose={() => setCreating(false)}
          onCreated={id => navigate(`/blueprints/${id}`)} />
      )}
    </div>
  )
}

function Group({ title, rows, empty }: { title: string; rows: BlueprintSummary[]; empty: string }) {
  return (
    <section aria-label={title}>
      <h2 className="mb-2 text-sm font-semibold text-gray-900 dark:text-gray-100">{title}</h2>
      {rows.length === 0 ? <p className="text-sm text-gray-500 dark:text-gray-400">{empty}</p> : (
        <div className="overflow-x-auto rounded-xl border border-gray-200 bg-white dark:border-gray-800 dark:bg-gray-900">
          <table className="w-full text-left text-sm">
            <caption className="sr-only">{title}</caption>
            <thead>
              <tr className="text-xs text-gray-500 dark:text-gray-400">
                <th scope="col" className="px-3 py-2 font-medium">Name</th>
                <th scope="col" className="px-3 py-2 font-medium">Owned by</th>
                <th scope="col" className="px-3 py-2 font-medium">State</th>
                <th scope="col" className="px-3 py-2 font-medium">Prefix</th>
                <th scope="col" className="px-3 py-2 font-medium">Changed</th>
              </tr>
            </thead>
            <tbody>
              {rows.map(b => (
                <tr key={b.id} className="border-t border-gray-100 dark:border-gray-800">
                  <th scope="row" className="px-3 py-2 font-normal">
                    <Link to={`/blueprints/${b.id}`} className="font-medium text-brand-700 hover:underline dark:text-brand-300">{b.name}</Link>
                    {b.description && <span className="block max-w-md truncate text-xs text-gray-500 dark:text-gray-400">{b.description}</span>}
                  </th>
                  <td className="px-3 py-2 text-gray-600 dark:text-gray-400">{b.ownerUnitName ?? '–'}</td>
                  <td className="px-3 py-2">{statusText(b)}</td>
                  <td className="px-3 py-2 font-mono">{b.numberPrefix}</td>
                  <td className="px-3 py-2 text-gray-600 dark:text-gray-400">{new Date(b.updatedAt).toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' })}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  )
}
