import { useMemo, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Link, useNavigate } from 'react-router-dom'
import { ArrowRight, Lock, Plus, Workflow } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { isFamily, useAuthorization } from '@/auth/useAuthorization'
import { Button } from '@/components/ui/Button'
import { EmptyState, LoadError } from '@/components/ui/EmptyState'
import { PageHeader } from '@/components/ui/PageHeader'
import { Spinner } from '@/components/ui/Spinner'
import { Eyebrow, MiniStat, Pill, RouteChips, Segmented, SidePanel } from '@/components/ui/blocks'
import { PERMISSIONS } from '@/lib/permissions'
import type { BlueprintSummary } from '@/organization/blueprintTypes'
import type { PanelLine } from '@/organization/panelTypes'
import { CreateBlueprintDialog } from '@/organization/components/blueprint/CreateBlueprintDialog'
import { askAnAdmin } from '@/organization/components/StatePanels'
import { decodeGraph, isHuman, returnsOf, routeRows, stepSummary } from '@/organization/model/blueprint'
import { columnsOf } from '@/organization/model/metro'
import { orgKeys } from '@/organization/queryKeys'
import { useOrgAccess } from '@/organization/useOrgAccess'
import { useOrgChoices } from '@/organization/useOrgChoices'
import { TEMPLATES_PATH } from '@/organization/useTurnOn'

/** The state of a blueprint in a few words. */
export function statusText(b: BlueprintSummary): string {
  if (b.status === 'archived') return 'Archived'
  if (b.currentVersion === null) return 'Draft, not in use yet'
  return b.hasDraft ? 'In use, changes not published' : 'In use'
}

const isLive = (b: BlueprintSummary) => b.status !== 'archived' && b.currentVersion !== null

type Group = 'live' | 'drafts' | 'team' | 'archived'

/** The steps of a blueprint's line in route order, with how many open jobs wait at each and whether one is late. */
export function routeOf(line: PanelLine | undefined, now = Date.now()) {
  if (!line) return []
  const stations = line.stations.filter(s => !s.older)
  const col = columnsOf(stations)
  return [...stations]
    .sort((a, b) => (col.get(a.id) ?? 0) - (col.get(b.id) ?? 0))
    .map(s => {
      const jobs = line.jobs.filter(j => j.stationId === s.id)
      const late = jobs.filter(j => j.clock === 'past_due' || (!!j.dueAt && Date.parse(j.dueAt) < now)).length
      return { id: s.id, label: s.label, jobs: jobs.length, late }
    })
}

function lateIn(line: PanelLine | undefined, now = Date.now()) {
  return (line?.jobs ?? []).filter(j => j.clock === 'past_due' || (!!j.dueAt && Date.parse(j.dueAt) < now)).length
}

/** One blueprint as a card: its name, what it is for, the route drawn as chips, and how its jobs are doing. */
function BlueprintCard({ b, line, selected, onSelect }: { b: BlueprintSummary; line?: PanelLine; selected: boolean; onSelect: () => void }) {
  const steps = routeOf(line)
  const open = line?.jobs.length ?? 0
  const late = lateIn(line)
  return (
    <button type="button" onClick={onSelect} aria-pressed={selected} aria-label={b.name}
      className={`flex min-w-0 flex-col gap-2.5 rounded-[14px] border bg-white p-4 text-left transition-all hover:-translate-y-px hover:shadow-card focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-500 dark:bg-gray-900 ${selected
        ? 'border-brand-500 ring-1 ring-brand-500 shadow-glow' : 'border-gray-200 dark:border-gray-800'}`}>
      <span className="flex flex-wrap items-center gap-2">
        <span className="font-bold text-gray-900 dark:text-gray-100">{b.name}</span>
        {b.kind === 'adhoc' && <Pill>Always here</Pill>}
        {b.status === 'archived' && <Pill>Archived</Pill>}
        {b.status !== 'archived' && b.currentVersion === null && <Pill tone="warn">Draft</Pill>}
        {isLive(b) && b.hasDraft && <Pill tone="warn">Changes not published</Pill>}
        {open > 0 && <Pill tone="brand" className="ml-auto">{open} open</Pill>}
      </span>
      {b.description && <span className="line-clamp-2 text-sm text-gray-600 dark:text-gray-400">{b.description}</span>}
      {steps.length > 0
        ? <RouteChips steps={steps.map(s => ({ label: s.label }))} />
        : b.kind === 'adhoc' ? <RouteChips steps={[{ label: 'Any team you pick', state: 'next' }]} /> : null}
      <span className="mt-auto flex items-center justify-between gap-2 border-t border-gray-100 pt-2.5 text-xs text-gray-500 dark:border-gray-800 dark:text-gray-400">
        <span>{b.kind === 'team' && b.ownerUnitName ? `Run by ${b.ownerUnitName}` : `${steps.length || 'No'} ${steps.length === 1 ? 'step' : 'steps'}`}</span>
        {late > 0 ? <span className="font-semibold text-bad">{late} late</span> : open > 0 ? <span>On time</span> : <span>No open jobs</span>}
      </span>
    </button>
  )
}

/** The selected blueprint: its route step by step with who does each, its jobs, and what may be done with it. */
function BlueprintPanel({ b, line, family }: { b: BlueprintSummary; line?: PanelLine; family: boolean }) {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const { names } = useOrgChoices()
  const detail = useQuery({ queryKey: orgKeys.blueprint(ws, b.id), queryFn: () => organizationApi.blueprint(b.id), retry: false })
  const graph = detail.data?.published?.graph ?? detail.data?.draft?.graph
  const rows = useMemo(() => (graph ? routeRows(decodeGraph(graph)).filter(r => isHuman(r.node.kind)) : []), [graph])
  const open = line?.jobs.length ?? 0
  const late = lateIn(line)
  const atStep = new Map(routeOf(line).map(s => [s.id, s]))
  return (
    <SidePanel label={`${b.name} details`}>
      <div>
        <Eyebrow>Blueprint · {statusText(b).toLowerCase()}</Eyebrow>
        <h2 className="mt-1 text-xl font-bold tracking-tight text-gray-900 dark:text-gray-50">{b.name}</h2>
        <p className="mt-1 text-sm text-gray-600 dark:text-gray-400">
          {b.description || (family ? 'How this kind of household job gets done.' : 'How this kind of work moves from team to team.')}
          {b.canStart && isLive(b) ? ' Anyone who may start one gets it moving; Jizza tells each team when it is their turn.' : ''}
        </p>
      </div>

      {detail.isError ? <LoadError what="the route" onRetry={() => void detail.refetch()} />
        : detail.isPending ? <div className="py-3" role="status"><Spinner /><span className="sr-only">Loading the route</span></div>
          : rows.length === 0 ? <p className="text-sm text-gray-500 dark:text-gray-400">{b.kind === 'adhoc' ? 'No fixed route: the person who starts a job picks the team, and they do it or pass it on.' : 'No steps drawn yet.'}</p>
            : (
              <ol className="flex flex-col">
                {rows.map((r, i) => {
                  const here = atStep.get(r.node.id)
                  return (
                    <li key={r.node.id} className="flex gap-3">
                      <span className="flex flex-col items-center">
                        <span className={`grid h-7 w-7 shrink-0 place-items-center rounded-full text-xs font-bold text-white bg-brand-600`}>{i + 1}</span>
                        {i < rows.length - 1 && <span aria-hidden="true" className="min-h-4 w-0.5 flex-1 bg-gray-200 dark:bg-gray-700" />}
                      </span>
                      <div className="min-w-0 pb-3.5">
                        <p className="text-sm font-semibold text-gray-900 dark:text-gray-100">{r.node.label}</p>
                        <p className="text-[0.8rem] text-gray-600 dark:text-gray-400">{stepSummary(r.node, names)}</p>
                        {returnsOf(r.node).length > 0 && <p className="text-xs text-gray-500 dark:text-gray-400">Fills in: {returnsOf(r.node).map(f => f.label || f.key.replace(/_/g, ' ')).join(', ')}</p>}
                        {r.sendBack.length > 0 && <p className="text-xs text-gray-500 dark:text-gray-400">Can send it back to {r.sendBack.join(', ')}</p>}
                        {here && here.jobs > 0 && (
                          <p className={`mt-0.5 text-xs font-semibold ${here.late ? 'text-bad' : 'text-brand-700 dark:text-brand-300'}`}>
                            {here.jobs} {here.jobs === 1 ? 'job' : 'jobs'} here now{here.late ? `, ${here.late} late` : ''}
                          </p>
                        )}
                      </div>
                    </li>
                  )
                })}
              </ol>
            )}

      {isLive(b) && (
        <div className="flex gap-2">
          <MiniStat value={open} label="open now" />
          <MiniStat value={late} label="late" tone={late > 0 ? 'bad' : 'neutral'} />
        </div>
      )}

      <div className="flex flex-wrap gap-1.5 border-t border-gray-100 pt-4 dark:border-gray-800">
        {b.canStart && isLive(b) && (
          <Link to={`/work/post?blueprint=${b.id}`} className="inline-flex items-center gap-1.5 rounded-lg bg-brand-600 px-3 py-1.5 text-sm font-semibold text-white hover:bg-brand-700">
            Start a job with this
          </Link>
        )}
        <Link to={`/blueprints/${b.id}`} className="inline-flex items-center gap-1.5 rounded-lg border border-gray-200 bg-white px-3 py-1.5 text-sm font-semibold text-gray-800 hover:bg-gray-50 dark:border-gray-700 dark:bg-gray-800 dark:text-gray-100">
          {b.canEdit ? 'Open and edit' : 'Open'}<ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
        </Link>
      </div>
      <p className="text-xs text-gray-500 dark:text-gray-400">
        Jobs from it are numbered <span className="font-mono">{b.numberPrefix}-1, {b.numberPrefix}-2…</span>
        {b.currentVersion !== null && <> · version {b.currentVersion}</>}
        {' '}· changed {new Date(b.updatedAt).toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' })}
      </p>
    </SidePanel>
  )
}

/**
 * Blueprints (spec 7.7, redesign 2026-12): the routes jobs follow, each drawn as its steps, with the selected
 * one explained step by step beside the list. In use first; drafts, one team's own and archived on a switch.
 */
export function Blueprints() {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const orgName = snapshot?.activeWorkspace.name ?? 'this organization'
  const family = isFamily(snapshot)
  const access = useOrgAccess()
  const navigate = useNavigate()
  const [group, setGroup] = useState<Group>('live')
  const [selectedId, setSelectedId] = useState<string | null>(null)
  const [creating, setCreating] = useState(false)
  const { org } = useOrgChoices()
  const archived = group === 'archived'
  const list = useQuery({ queryKey: orgKeys.blueprintList(ws, archived), queryFn: () => organizationApi.blueprints(archived), retry: false })
  const panel = useQuery({ queryKey: orgKeys.panel(ws), queryFn: organizationApi.panel, retry: false, refetchInterval: 60_000 })
  const lines = useMemo(() => new Map((panel.data?.lines ?? []).map(l => [l.blueprintId, l])), [panel.data])

  const canCompany = access.can(PERMISSIONS.BLUEPRINT_COMPANY_DESIGN)
  const canTeam = access.can(PERMISSIONS.BLUEPRINT_DESIGN)
  const canCreate = canCompany || canTeam
  const canTemplates = access.can(PERMISSIONS.ORG_TEMPLATES_INSTALL)

  if (list.isError) return <div className="page"><LoadError what="blueprints" onRetry={() => void list.refetch()} /></div>
  if (list.isPending) {
    return <div className="page flex justify-center py-16" role="status"><Spinner /><span className="sr-only">Loading blueprints</span></div>
  }

  const shared = list.data.filter(b => b.kind !== 'team')
  const groups: Record<Group, BlueprintSummary[]> = {
    // The built-in one-off route is always there; it goes last so the organization's own routes lead.
    live: shared.filter(isLive).sort((a, b) => Number(a.kind === 'adhoc') - Number(b.kind === 'adhoc')),
    drafts: shared.filter(b => !isLive(b) && b.status !== 'archived'),
    team: list.data.filter(b => b.kind === 'team' && b.status !== 'archived'),
    archived: list.data.filter(b => b.status === 'archived'),
  }
  const rows = groups[group]
  const selected = rows.find(b => b.id === selectedId) ?? rows[0]
  const moving = panel.data?.openJobs ?? 0
  const options: { id: Group; label: string }[] = [
    { id: 'live', label: `In use · ${groups.live.length}` },
    { id: 'drafts', label: `Drafts · ${groups.drafts.length}` },
    ...(groups.team.length > 0 || group === 'team' ? [{ id: 'team' as const, label: `One team's own · ${groups.team.length}` }] : []),
    { id: 'archived', label: 'Archived' },
  ]
  const emptyWords: Record<Group, string> = {
    live: 'Nothing is in use yet. Open a draft and publish it to let people start jobs on it.',
    drafts: 'No drafts. New blueprints start here until you publish them.',
    team: 'No team has its own blueprint yet.',
    archived: 'Nothing is archived.',
  }

  return (
    <div className="page">
      <PageHeader icon={Workflow} title="Blueprints"
        badges={access.data && !canCreate && (
          <span title={`You can look at blueprints but not make them. ${askAnAdmin(orgName)}`}
            className="inline-flex items-center gap-1 rounded-full bg-gray-100 px-2.5 py-0.5 text-xs font-semibold text-gray-700 dark:bg-gray-800 dark:text-gray-300">
            <Lock className="h-3 w-3" aria-hidden="true" />View only
          </span>
        )}
        description={family
          ? `How each kind of household job gets done at ${orgName}: who does each step, and by when.`
          : `How each kind of work moves through ${orgName}: which team does each step, and by when.`}
        actions={(
          <>
            {canCreate && <Button size="sm" onClick={() => setCreating(true)}><Plus className="h-4 w-4" />New blueprint</Button>}
          </>
        )} />

      {access.isError && (
        <div role="alert" className="mb-4 flex flex-wrap items-center gap-2 rounded-lg bg-bad-soft px-3 py-2 text-sm text-bad">
          <p>Couldn’t read what you may do here, so no change buttons are shown.</p>
          <Button size="sm" variant="secondary" onClick={() => void access.refetch()}>Try again</Button>
        </div>
      )}

      {list.data.length === 0 && !archived ? (
        <EmptyState icon={Workflow} title="No blueprints yet"
          description={canCreate
            ? 'A blueprint is the route one kind of work follows, like "Bug: Support, then Engineering, then QA". Start from a ready-made one or draw your own.'
            : `Nothing has been drawn yet. ${askAnAdmin(orgName)}`}
          action={canCreate ? { label: 'New blueprint', onClick: () => setCreating(true) } : undefined} />
      ) : (
        <>
          <div className="mb-4 flex flex-wrap items-center gap-3">
            <Segmented label="Show blueprints" options={options} value={group} onChange={g => { setGroup(g); setSelectedId(null) }} />
            <span className="flex-1" />
            {moving > 0 && <span className="text-sm text-gray-600 dark:text-gray-400"><b className="text-gray-900 dark:text-gray-100">{moving} {moving === 1 ? 'job' : 'jobs'}</b> moving on these right now</span>}
          </div>
          <div className="flex flex-col-reverse gap-5 xl:flex-row xl:items-start">
            <section aria-label={options.find(o => o.id === group)?.label.replace(/ · \d+$/, '')} className="grid min-w-0 flex-1 grid-cols-1 content-start gap-3.5 lg:grid-cols-2">
              {rows.length === 0 && <p className="rounded-[14px] border border-dashed border-gray-300 px-4 py-6 text-sm text-gray-500 dark:border-gray-700 dark:text-gray-400 lg:col-span-2">{emptyWords[group]}</p>}
              {rows.map(b => <BlueprintCard key={b.id} b={b} line={lines.get(b.id)} selected={selected?.id === b.id} onSelect={() => setSelectedId(b.id)} />)}
              {canTemplates && group === 'live' && (
                <Link to={TEMPLATES_PATH} className="flex flex-col justify-center gap-1.5 rounded-[14px] border-[1.5px] border-dashed border-gray-300 bg-gray-50 p-4 hover:border-brand-400 dark:border-gray-700 dark:bg-gray-800/40">
                  <span className="font-bold text-gray-900 dark:text-gray-100">Start from a ready-made one</span>
                  <span className="text-sm text-gray-600 dark:text-gray-400">Routes already drawn for common work: onboarding, leave, bugs, client projects and more.</span>
                  <span className="text-sm font-semibold text-brand-700 dark:text-brand-300">Browse ready-made blueprints →</span>
                </Link>
              )}
            </section>
            {selected && <BlueprintPanel key={selected.id} b={selected} line={lines.get(selected.id)} family={family} />}
          </div>
        </>
      )}

      {creating && (
        <CreateBlueprintDialog org={org} canCompany={canCompany} canTeam={canTeam} onClose={() => setCreating(false)}
          onCreated={id => navigate(`/blueprints/${id}`)} />
      )}
    </div>
  )
}
