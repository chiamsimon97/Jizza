import { useMemo, useState } from 'react'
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
import { LevelsCard } from '@/organization/components/LevelsCard'
import { PositionDialogs, type PositionDialog } from '@/organization/components/PositionDialogs'
import { PositionsMatrix } from '@/organization/components/PositionsMatrix'
import { askAnAdmin, ViewingAs } from '@/organization/components/StatePanels'
import { buildMatrix, SCOPES } from '@/organization/model/access'
import { orgKeys } from '@/organization/queryKeys'
import { useOrgAccess } from '@/organization/useOrgAccess'

/** Positions and access (spec 7.3): who holds what, by position, and a check of one person. */
export function Positions() {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const orgName = snapshot?.activeWorkspace.name ?? 'this organization'
  const access = useOrgAccess()
  const [dialog, setDialog] = useState<PositionDialog | null>(null)
  const [notice, setNotice] = useState('')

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
      <PageHeader icon={KeyRound} title="Job titles and access"
        description={`What each job title at ${orgName} may do, and where.`}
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
          <h2 className="font-semibold text-gray-900 dark:text-gray-100">Job titles against permissions</h2>
          <p className="mt-0.5 mb-3 text-sm text-gray-500 dark:text-gray-400">
            A tick shows the scope the position gives. The account role is a ceiling: a position never widens it.
            * A grant of a permission that only an Owner or Admin may hold takes effect only for a person with that account role.
          </p>
          {matrix.rows.length === 0 ? (
            <div role="status" className="rounded-lg border border-dashed border-gray-300 px-4 py-8 text-center dark:border-gray-700">
              <h3 className="text-sm font-semibold text-gray-900 dark:text-gray-100">No job titles yet</h3>
              <p className="mt-1 text-sm text-gray-500 dark:text-gray-400">
                Start from a template or add your first job title.{canManage && !hasLevels ? ' Add a level first.' : ''}
              </p>
              {canManage && hasLevels && (
                <Button size="sm" className="mt-3" onClick={() => setDialog({ kind: 'addPosition' })}>Add a job title</Button>
              )}
            </div>
          ) : (
            <PositionsMatrix rows={matrix.rows}
              onEdit={canManage ? row => setDialog({ kind: 'editPosition', row }) : undefined}
              onRemove={canManage ? row => setDialog({ kind: 'removePosition', row }) : undefined} />
          )}
          <dl className="mt-3 grid gap-x-6 gap-y-1 text-xs text-gray-500 dark:text-gray-400 sm:grid-cols-2">
            {SCOPES.map(s => (
              <div key={s.value} className="flex gap-2"><dt className="w-28 shrink-0 font-medium text-gray-700 dark:text-gray-300">{s.label}</dt><dd>{s.covers}</dd></div>
            ))}
          </dl>
          <p className="mt-2 text-xs text-gray-500 dark:text-gray-400">
            An Owner holds every permission here without a job title. An Admin holds the structure permissions at org level
            without a job title, and still needs a job title for anything about jobs.
          </p>
        </Card>

        <LevelsCard rows={matrix.levels} canManage={canManage}
          onAdd={() => setDialog({ kind: 'addLevel' })}
          onEdit={row => setDialog({ kind: 'editLevel', row })}
          onRemove={row => setDialog({ kind: 'removeLevel', row })} />

        {access.data && <CheckPerson members={tree.data.members} canCheck={canManage} orgName={orgName} />}
      </div>

      <PositionDialogs dialog={dialog} levels={tree.data.levels}
        onClose={() => setDialog(null)} onDone={message => setNotice(message)} />
    </div>
  )
}
