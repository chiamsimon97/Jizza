import { useEffect, useMemo, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { ChevronsDownUp, ChevronsUpDown, Lock, Network, Plane, Plus, UserX } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { Button } from '@/components/ui/Button'
import { LoadError } from '@/components/ui/EmptyState'
import { PageHeader } from '@/components/ui/PageHeader'
import { Spinner } from '@/components/ui/Spinner'
import { PERMISSIONS } from '@/lib/permissions'
import { buildChart, flatten, type SeatEntry, type UnitNode } from '@/organization/model/chart'
import { dayIn } from '@/organization/model/away'
import { orgKeys } from '@/organization/queryKeys'
import { useOrgClock } from '@/organization/useOrgClock'
import { errorText, useOrgActions } from '@/organization/useOrgActions'
import { useOrgAccess } from '@/organization/useOrgAccess'
import { TEMPLATES_PATH } from '@/organization/useTurnOn'
import type { ChartActions } from '@/organization/components/actions'
import { ChartDiagram } from '@/organization/components/ChartDiagram'
import { ChartDialogs, type ChartDialog } from '@/organization/components/ChartDialogs'
import { ChartTree } from '@/organization/components/ChartTree'
import { Directory } from '@/organization/components/Directory'
import { SeatNotice } from '@/organization/components/SeatNotice'
import { askAnAdmin, ChartEmpty, ViewingAs } from '@/organization/components/StatePanels'

type View = 'tree' | 'diagram' | 'directory'
const VIEWS: { id: View; label: string }[] = [
  { id: 'tree', label: 'Tree' }, { id: 'diagram', label: 'Diagram' }, { id: 'directory', label: 'Directory' },
]

/** The org chart (spec 7.2): a collapsible tree, a diagram and a directory of the same units, seats and people. */
export function OrgChart() {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const orgName = snapshot?.activeWorkspace.name ?? 'this organization'
  const [params, setParams] = useSearchParams()
  const view: View = VIEWS.some(v => v.id === params.get('view')) ? (params.get('view') as View) : 'tree'
  const [dialog, setDialog] = useState<ChartDialog | null>(null)
  const [notice, setNotice] = useState('')
  const [failure, setFailure] = useState('')
  const [collapsed, setCollapsed] = useState<Set<string>>(new Set())
  const { updateUnit } = useOrgActions()
  const access = useOrgAccess()
  const clock = useOrgClock()
  const today = dayIn(clock.now, clock.orgZone)
  const me = snapshot?.userId
  const myName = access.data?.displayName ?? access.data?.email ?? 'You'
  const hasSeat = (access.data?.seats.length ?? 0) > 0
  const wantsAway = params.get('away') === 'me'
  // My work sends a person here to set their leave, where the preview can be shown.
  useEffect(() => {
    if (!wantsAway || !access.data || !me) return
    if (access.data.seats.length > 0) setDialog({ kind: 'away', person: { userId: me, name: myName }, self: true })
    setParams(prev => { const n = new URLSearchParams(prev); n.delete('away'); return n }, { replace: true })
  }, [wantsAway, access.data, me, myName, setParams])

  const tree = useQuery({ queryKey: orgKeys.tree(ws), queryFn: organizationApi.tree, retry: false })
  const chart = useMemo(() => (tree.data ? buildChart(tree.data) : null), [tree.data])

  if (tree.isError) return <div className="page"><LoadError what="the org chart" onRetry={() => void tree.refetch()} /></div>
  if (tree.isPending || !chart || !tree.data) {
    return <div className="page flex justify-center py-16" role="status"><Spinner /><span className="sr-only">Loading the org chart</span></div>
  }

  const canTree = access.can(PERMISSIONS.ORG_TREE_MANAGE)
  const canSeats = access.can(PERMISSIONS.ORG_SEATS_MANAGE)
  const root = chart.roots[0]
  const nodes = flatten(chart.roots)
  const unseated = access.data != null && access.data.seats.length === 0
  const viewOnly = access.data != null && !canTree && !canSeats

  const setView = (v: View) => setParams(prev => { const n = new URLSearchParams(prev); n.set('view', v); return n }, { replace: true })
  const toggle = (id: string) => setCollapsed(prev => {
    const next = new Set(prev)
    if (!next.delete(id)) next.add(id)
    return next
  })
  const openInTree = (unitId: string) => {
    setCollapsed(prev => { const next = new Set(prev); next.delete(unitId); return next })
    setView('tree')
    setTimeout(() => document.getElementById(`unit-${unitId}`)?.scrollIntoView?.({ block: 'start' }), 0)
  }
  const done = (message: string) => { setFailure(''); setNotice(message) }

  const actions: ChartActions = {
    canTree, canSeats,
    addUnit: node => setDialog({ kind: 'addUnit', node }),
    renameUnit: node => setDialog({ kind: 'renameUnit', node }),
    moveUnit: node => setDialog({ kind: 'moveUnit', node }),
    archiveUnit: node => setDialog({ kind: 'archiveUnit', node }),
    addSeat: node => setDialog({ kind: 'addSeat', node }),
    notes: node => setDialog({ kind: 'notes', node }),
    seatPerson: (entry: SeatEntry) => setDialog({ kind: 'seatPerson', entry }),
    handOver: (entry: SeatEntry) => setDialog({ kind: 'handOver', entry }),
    meUserId: me,
    today,
    setAway: (entry: SeatEntry) => {
      const userId = entry.seat.holderUserId
      if (userId) setDialog({ kind: 'away', person: { userId, name: entry.holderLabel ?? 'this person' }, self: userId === me })
    },
    makeHead: (node: UnitNode, entry: SeatEntry) => {
      setNotice(''); setFailure('')
      updateUnit.mutate({ id: node.unit.id, patch: { headSeatId: entry.seat.id } }, {
        onSuccess: () => done(`${entry.seat.title} is now the head seat of ${node.unit.name}.`),
        onError: err => setFailure(errorText(err)),
      })
    },
  }

  const empty = chart.units <= 1 && chart.seats === 0

  return (
    <div className="page">
      <PageHeader icon={Network} title="Org chart"
        description={`Teams, seats and the people in them at ${orgName}.`}
        actions={(
          <>
            {hasSeat && me && (
              <Button size="sm" variant="secondary" onClick={() => setDialog({ kind: 'away', person: { userId: me, name: myName }, self: true })}>
                <Plane className="h-4 w-4" />My out of office
              </Button>
            )}
            {canTree && root && <Button size="sm" onClick={() => actions.addUnit(root)}><Plus className="h-4 w-4" />Add team</Button>}
          </>
        )} />
      <ViewingAs access={access.data} />

      <div className="mb-4 space-y-3">
        {access.data && access.data.seats.length > 0 && (
          <SeatNotice orgName={orgName} dismissKey={`jizza.org.seat-notice.${ws}.${access.data.userId}`} />
        )}
        {unseated && (
          <div role="note" className="flex items-start gap-2 rounded-lg bg-yellow-50 px-3 py-2 text-sm text-yellow-800 dark:bg-yellow-900/20 dark:text-yellow-300">
            <UserX className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <p>
              You are a member with no seat yet. You can see the org chart; jobs come from seats.{' '}
              {canSeats ? 'Use "Seat a person" on a vacant seat to take it.' : `Ask an Admin of ${orgName} to seat you.`}
            </p>
          </div>
        )}
        {viewOnly && (
          <div role="note" className="flex items-start gap-2 rounded-lg bg-gray-100 px-3 py-2 text-sm text-gray-700 dark:bg-gray-800 dark:text-gray-300">
            <Lock className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <p>You can look at the chart but not change it. {askAnAdmin(orgName)}</p>
          </div>
        )}
        {notice && <p role="status" className="rounded-lg bg-green-50 px-3 py-2 text-sm text-green-700 dark:bg-green-950/40 dark:text-green-300">{notice}</p>}
        {failure && <p role="alert" className="rounded-lg bg-red-50 px-3 py-2 text-sm text-red-600 dark:bg-red-950/40 dark:text-red-300">{failure}</p>}
      </div>

      {empty ? (
        <ChartEmpty onAddUnit={canTree && root ? () => actions.addUnit(root) : undefined}
          onAddSeat={canSeats && root ? () => actions.addSeat(root) : undefined}
          templatesHref={access.can(PERMISSIONS.ORG_TEMPLATES_INSTALL) ? TEMPLATES_PATH : undefined} />
      ) : (
        <>
          <div className="mb-3 flex flex-wrap items-center gap-2">
            <div role="group" aria-label="Chart view" className="inline-flex rounded-lg border border-gray-200 p-0.5 dark:border-gray-700">
              {VIEWS.map(v => (
                <button key={v.id} type="button" aria-pressed={view === v.id} onClick={() => setView(v.id)}
                  className={`rounded-md px-3 py-1 text-sm font-medium ${view === v.id ? 'bg-brand-100/70 text-brand-700 dark:bg-brand-500/20 dark:text-brand-300' : 'text-gray-600 hover:text-gray-900 dark:text-gray-400 dark:hover:text-gray-100'}`}>
                  {v.label}
                </button>
              ))}
            </div>
            {view === 'tree' && (
              <>
                <Button size="sm" variant="ghost" onClick={() => setCollapsed(new Set(nodes.map(n => n.unit.id)))}><ChevronsDownUp className="h-4 w-4" />Collapse all</Button>
                <Button size="sm" variant="ghost" onClick={() => setCollapsed(new Set())}><ChevronsUpDown className="h-4 w-4" />Expand all</Button>
              </>
            )}
            <span className="text-xs text-gray-500 dark:text-gray-400">{chart.units} {chart.units === 1 ? 'team' : 'teams'}, {chart.seats} {chart.seats === 1 ? 'seat' : 'seats'}</span>
          </div>
          {view === 'tree' && <ChartTree roots={chart.roots} collapsed={collapsed} toggle={toggle} actions={actions} />}
          {view === 'diagram' && <ChartDiagram roots={chart.roots} onOpen={openInTree} />}
          {view === 'directory' && <Directory chart={chart} members={tree.data.members} />}
        </>
      )}

      <ChartDialogs dialog={dialog} chart={chart} members={tree.data.members} positions={tree.data.positions}
        onClose={() => setDialog(null)} onDone={done} />
    </div>
  )
}
