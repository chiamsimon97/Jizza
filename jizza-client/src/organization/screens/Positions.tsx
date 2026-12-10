import { useMemo, useState } from 'react'
import { Info } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import { KeyRound, Lock, Plus } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { Button } from '@/components/ui/Button'
import { Card } from '@/components/ui/Card'
import { LoadError } from '@/components/ui/EmptyState'
import { PageHeader } from '@/components/ui/PageHeader'
import { Spinner } from '@/components/ui/Spinner'
import { PERMISSIONS } from '@/lib/permissions'
import { CheckPerson } from '@/organization/components/CheckPerson'
import { JobTitleList } from '@/organization/components/JobTitleList'
import { Segmented } from '@/components/ui/Tabs'
import { PositionDialogs, type PositionDialog } from '@/organization/components/PositionDialogs'
import { PositionsMatrix } from '@/organization/components/PositionsMatrix'
import { askAnAdmin, ViewingAs } from '@/organization/components/StatePanels'
import { buildMatrix, SCOPES } from '@/organization/model/access'
import { orgKeys } from '@/organization/queryKeys'
import { useOrgAccess } from '@/organization/useOrgAccess'

/**
 * Job titles and access (spec 7.3). Job titles are listed by level, each saying in words what it lets a
 * person do and how far that reaches; "Compare all" shows the full grid. Below: how access works and a
 * check of one person.
 */
export function Positions() {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const orgName = snapshot?.activeWorkspace.name ?? 'this organization'
  const access = useOrgAccess()
  const [dialog, setDialog] = useState<PositionDialog | null>(null)
  const [notice, setNotice] = useState('')
  const [view, setView] = useState<'levels' | 'compare'>('levels')

  const tree = useQuery({ queryKey: orgKeys.tree(ws), queryFn: organizationApi.tree, retry: false })
  const matrix = useMemo(
    () => (tree.data ? buildMatrix(tree.data.levels, tree.data.positions, tree.data.seats) : null),
    [tree.data],
  )

  if (tree.isError) return <div className="page"><LoadError what="job titles and access" onRetry={() => void tree.refetch()} /></div>
  if (tree.isPending || !matrix || !tree.data) {
    return <div className="page flex justify-center py-16" role="status"><Spinner /><span className="sr-only">Loading job titles and access</span></div>
  }

  const canManage = access.can(PERMISSIONS.ORG_POSITIONS_MANAGE)
  const viewOnly = access.data != null && !canManage
  const hasLevels = matrix.levels.length > 0

  return (
    <div className="page">
      <PageHeader icon={KeyRound} title="Roles and access"
        description={`A job title says what the person in a role may do at ${orgName}, and how far it reaches. Each role on the org chart has one job title; assign a person to a role to give them its access.`}
        actions={canManage && (
          <Button size="sm" disabled={!hasLevels} onClick={() => setDialog({ kind: 'addPosition' })}>
            <Plus className="h-4 w-4" />Add a job title
          </Button>
        )} />
      <ViewingAs access={access.data} />

      <div className="mb-4 space-y-3">
        {viewOnly && (
          <div role="note" className="flex items-start gap-2 rounded-lg bg-gray-100 px-3 py-2 text-sm text-gray-700 dark:bg-gray-800 dark:text-gray-300">
            <Lock className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <p>You can look at job titles and levels but not change them. {askAnAdmin(orgName)}</p>
          </div>
        )}
        {access.isError && (
          <div role="alert" className="flex flex-wrap items-center gap-2 rounded-lg bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950/40 dark:text-red-300">
            <p>Couldn't read what you may do here, so no change buttons are shown.</p>
            <Button size="sm" variant="secondary" onClick={() => void access.refetch()}>Try again</Button>
          </div>
        )}
        {notice && <p role="status" className="rounded-lg bg-green-50 px-3 py-2 text-sm text-green-700 dark:bg-green-950/40 dark:text-green-300">{notice}</p>}
      </div>

      <div className="space-y-4">
        <Card padding="lg">
          <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
            <h2 className="font-semibold text-gray-900 dark:text-gray-100">Job titles</h2>
            {matrix.rows.length > 0 && (
              <Segmented label="How to show job titles" value={view} onChange={setView}
                items={[{ value: 'levels', label: 'By level' }, { value: 'compare', label: 'Compare all' }]} />
            )}
          </div>
          {matrix.rows.length === 0 ? (
            <div role="status" className="rounded-lg border border-dashed border-gray-300 px-4 py-8 text-center dark:border-gray-700">
              <h3 className="text-sm font-semibold text-gray-900 dark:text-gray-100">No job titles yet</h3>
              <p className="mt-1 text-sm text-gray-500 dark:text-gray-400">
                Start from a template or add your first job title.{canManage && !hasLevels ? ' Add a level first.' : ''}
              </p>
              {canManage && hasLevels && (
                <Button size="sm" className="mt-3" onClick={() => setDialog({ kind: 'addPosition' })}>Add a job title</Button>
              )}
              {canManage && !hasLevels && (
                <Button size="sm" className="mt-3" onClick={() => setDialog({ kind: 'addLevel' })}>Add a level</Button>
              )}
            </div>
          ) : null}
          {(matrix.rows.length > 0 ? view === 'levels' : hasLevels) ? (
            <div className={matrix.rows.length === 0 ? 'mt-4' : ''}><JobTitleList rows={matrix.rows} levels={matrix.levels}
              onEdit={canManage ? row => setDialog({ kind: 'editPosition', row }) : undefined}
              onRemove={canManage ? row => setDialog({ kind: 'removePosition', row }) : undefined}
              onRenameLevel={canManage ? row => setDialog({ kind: 'editLevel', row }) : undefined}
              onRemoveLevel={canManage ? row => setDialog({ kind: 'removeLevel', row }) : undefined}
              onAddLevel={canManage ? () => setDialog({ kind: 'addLevel' }) : undefined} /></div>
          ) : matrix.rows.length > 0 && (
            <PositionsMatrix rows={matrix.rows}
              onEdit={canManage ? row => setDialog({ kind: 'editPosition', row }) : undefined}
              onRemove={canManage ? row => setDialog({ kind: 'removePosition', row }) : undefined} />
          )}

          <details className="mt-5 rounded-panel bg-gray-50 px-4 py-3 text-sm text-gray-600 dark:bg-gray-800/50 dark:text-gray-300">
            <summary className="flex cursor-pointer items-center gap-2 font-medium text-gray-800 dark:text-gray-100">
              <Info className="h-4 w-4" aria-hidden="true" />How access works
            </summary>
            <div className="mt-3 space-y-2">
              <p>A job title can never give more than the person's account role allows. Some permissions are for Owners and Admins only; on anyone else they do nothing.</p>
              <p>An Owner can do everything here without a job title. An Admin can manage the org chart without one, but needs a job title for anything about jobs.</p>
              <p>Members, apps, devices and permissions for agents come from the account role, not from job titles.</p>
              <dl className="grid gap-x-6 gap-y-1 pt-1 text-xs sm:grid-cols-2">
                {SCOPES.map(s => (
                  <div key={s.value} className="flex gap-2"><dt className="w-32 shrink-0 font-medium text-gray-700 dark:text-gray-200">{s.label}</dt><dd>{s.covers}</dd></div>
                ))}
              </dl>
            </div>
          </details>
        </Card>

        {access.data && <CheckPerson members={tree.data.members} canCheck={canManage} orgName={orgName} />}
      </div>

      <PositionDialogs dialog={dialog} levels={tree.data.levels}
        onClose={() => setDialog(null)} onDone={message => setNotice(message)} />
    </div>
  )
}
