import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Link, useNavigate } from 'react-router-dom'
import { ChevronRight, Lock, Plus, Workflow } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { isFamily, useAuthorization } from '@/auth/useAuthorization'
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
  if (b.currentVersion === null) return 'Draft, not live yet'
  return b.hasDraft ? `Live (version ${b.currentVersion}), changes not published` : `Live (version ${b.currentVersion})`
}

const isLive = (b: BlueprintSummary) => b.status !== 'archived' && b.currentVersion !== null

function StatusChip({ b }: { b: BlueprintSummary }) {
  const tone = b.status === 'archived' ? 'bg-gray-100 text-gray-600 dark:bg-gray-800 dark:text-gray-300'
    : isLive(b) ? 'bg-ok-soft text-ok' : 'bg-warn-soft text-warn'
  const word = b.status === 'archived' ? 'Archived' : isLive(b) ? `Live · v${b.currentVersion}` : 'Draft'
  return <span className={`inline-flex shrink-0 items-center rounded-full px-2 py-0.5 text-xs font-medium ${tone}`}>{word}</span>
}

/**
 * Blueprints (spec 7.7): the routes jobs follow. Live ones come first, then drafts, then the ones a
 * single team runs (used inside other blueprints). A Family sees household words.
 */
export function Blueprints() {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const orgName = snapshot?.activeWorkspace.name ?? 'this organization'
  const family = isFamily(snapshot)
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

  const shared = list.data.filter(b => b.kind !== 'team')
  const live = shared.filter(isLive)
  const drafts = shared.filter(b => !isLive(b) && b.status !== 'archived')
  const archivedRows = shared.filter(b => b.status === 'archived')
  const team = list.data.filter(b => b.kind === 'team')

  return (
    <div className="page">
      <PageHeader icon={Workflow} title="Blueprints"
        description={family
          ? `A blueprint is how a kind of household job gets done at ${orgName}: who does each step, by when, and what comes back.`
          : `A blueprint is the route a kind of job follows at ${orgName}: who does each step, by when, and what comes back.`}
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
        Show archived
      </label>

      {list.data.length === 0 ? (
        <EmptyState icon={Workflow} title="No blueprints yet"
          description={canCreate ? 'Install a template or draw the first blueprint.' : `Nothing has been drawn yet. ${askAnAdmin(orgName)}`}
          action={canCreate ? { label: 'New blueprint', onClick: () => setCreating(true) } : undefined} />
      ) : (
        <div className="space-y-6">
          <Group title="Live" hint="People can post jobs on these now." rows={live} empty="Nothing is live yet. Open a draft and publish it to let people post jobs." />
          <Group title="Drafts" hint="Not live yet. Open one to finish its steps and publish it." rows={drafts} empty="No drafts." />
          {team.length > 0 && <Group title="Run by one team" hint="A team's own route. Other blueprints can hand a step to it." rows={team} empty="" showOwner />}
          {archivedRows.length > 0 && <Group title="Archived" rows={archivedRows} empty="" />}
        </div>
      )}

      {creating && (
        <CreateBlueprintDialog org={org} canCompany={canCompany} canTeam={canTeam} onClose={() => setCreating(false)}
          onCreated={id => navigate(`/blueprints/${id}`)} />
      )}
    </div>
  )
}

function Group({ title, hint, rows, empty, showOwner }: { title: string; hint?: string; rows: BlueprintSummary[]; empty: string; showOwner?: boolean }) {
  return (
    <section aria-label={title}>
      <div className="mb-2 flex flex-wrap items-baseline gap-x-2">
        <h2 className="text-sm font-semibold text-gray-900 dark:text-gray-100">{title}</h2>
        {rows.length > 0 && <span className="text-xs text-gray-500 dark:text-gray-400">{rows.length}</span>}
        {hint && <p className="w-full text-xs text-gray-500 dark:text-gray-400 sm:w-auto">{hint}</p>}
      </div>
      {rows.length === 0 ? <p className="rounded-panel border border-dashed border-gray-300 px-4 py-3 text-sm text-gray-500 dark:border-gray-700 dark:text-gray-400">{empty}</p> : (
        <ul className="divide-y divide-gray-100 overflow-hidden rounded-panel border border-gray-200 bg-white shadow-card dark:divide-gray-800 dark:border-gray-800 dark:bg-gray-900">
          {rows.map(b => (
            <li key={b.id}>
              <Link to={`/blueprints/${b.id}`} className="group flex items-center gap-4 px-4 py-3 transition-colors hover:bg-gray-50 dark:hover:bg-gray-800/60">
                <span className="min-w-0 flex-1">
                  <span className="flex flex-wrap items-center gap-2">
                    <span className="font-medium text-gray-900 group-hover:text-brand-700 dark:text-gray-100 dark:group-hover:text-brand-300">{b.name}</span>
                    <StatusChip b={b} />
                    {b.kind === 'adhoc' && <span className="rounded-full bg-gray-100 px-2 py-0.5 text-xs text-gray-600 dark:bg-gray-800 dark:text-gray-300">Built in</span>}
                    {isLive(b) && b.hasDraft && <span className="text-xs text-warn">Changes not published</span>}
                  </span>
                  {b.description && <span className="mt-0.5 block truncate text-sm text-gray-500 dark:text-gray-400">{b.description}</span>}
                  <span className="mt-1 flex flex-wrap gap-x-3 text-xs text-gray-500 dark:text-gray-400">
                    {showOwner && b.ownerUnitName && <span>Run by {b.ownerUnitName}</span>}
                    <span title="Job numbers">Jobs numbered <span className="font-mono">{b.numberPrefix}-1, {b.numberPrefix}-2…</span></span>
                    <span>Changed {new Date(b.updatedAt).toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' })}</span>
                  </span>
                </span>
                <ChevronRight className="h-4 w-4 shrink-0 text-gray-400 group-hover:text-gray-600" aria-hidden="true" />
              </Link>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}
