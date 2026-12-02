import { useCallback, useMemo, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { Archive, ArrowLeft, Lock, Undo2, Workflow } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { Button } from '@/components/ui/Button'
import { Dialog } from '@/components/ui/Dialog'
import { EmptyState, LoadError } from '@/components/ui/EmptyState'
import { Spinner } from '@/components/ui/Spinner'
import { useHistory } from '@/components/workflow/history'
import { ApiError } from '@/lib/api'
import { PERMISSIONS } from '@/lib/permissions'
import type {
  BlueprintDetail, BlueprintField, BpGraph, CheckReport, DraftInput, DryRunResult, HealthWarning, PublishResult,
} from '@/organization/blueprintTypes'
import { BlueprintBoard } from '@/organization/components/blueprint/BlueprintBoard'
import { CheckStrip } from '@/organization/components/blueprint/CheckStrip'
import { DetailsCard, PREFIX_OK, type BlueprintDetails } from '@/organization/components/blueprint/DetailsCard'
import { DryRunSection } from '@/organization/components/blueprint/DryRunSection'
import { ReplaySection } from '@/organization/components/blueprint/ReplaySection'
import { HealthWarnings } from '@/organization/components/blueprint/HealthWarnings'
import { RouteList } from '@/organization/components/blueprint/RouteList'
import { StepPanel } from '@/organization/components/blueprint/StepPanel'
import { MustHandBackCard, UsedByCard, contractFor, useTeamUses } from '@/organization/components/blueprint/TeamPanels'
import { RepeatsCard } from '@/organization/components/blueprint/RepeatsCard'
import { VersionsCard } from '@/organization/components/blueprint/VersionsList'
import { askAnAdmin } from '@/organization/components/StatePanels'
import { decodeGraph, pruneVisibility } from '@/organization/model/blueprint'
import { byStep, errorsOf, problemsOf, refusedProblems } from '@/organization/model/checks'
import { trailOf } from '@/organization/model/dryrun'
import { orgKeys } from '@/organization/queryKeys'
import { useBlueprintActions } from '@/organization/useBlueprintActions'
import { useDraftSaver } from '@/organization/useDraftSaver'
import { useOrgAccess } from '@/organization/useOrgAccess'
import { errorText } from '@/organization/useOrgActions'
import { useOrgChoices } from '@/organization/useOrgChoices'
import { useWideScreen } from '@/organization/useWideScreen'

/** What the designer edits: the route, the two field lists and the details, saved together as one draft. */
interface Working {
  graph: BpGraph
  startForm: BlueprintField[]
  handBack: BlueprintField[]
  details: BlueprintDetails
}

function makeWorking(detail: BlueprintDetail): Working {
  const source = detail.draft ?? detail.published
  return {
    graph: decodeGraph(source?.graph),
    startForm: source?.startForm ?? [],
    handBack: source?.handBack ?? [],
    details: {
      name: detail.summary.name, description: detail.summary.description, numberPrefix: detail.summary.numberPrefix,
      startRule: detail.startRule ?? { positions: [], units: [], everyoneInScope: false }, allowConfidential: detail.summary.allowConfidential,
    },
  }
}

/**
 * The draft as the server takes it. A name or prefix that is not valid yet is left out, so the old one is kept
 * while typing; so is a start rule nobody changed, which the server would refuse if a position in it has been archived since.
 */
export function draftPayload(w: Working, base?: Working): DraftInput {
  const d = w.details
  return {
    name: d.name.trim() || undefined,
    description: d.description,
    numberPrefix: PREFIX_OK.test(d.numberPrefix) ? d.numberPrefix : undefined,
    startRule: base && d.startRule === base.details.startRule ? undefined : d.startRule,
    allowConfidential: d.allowConfidential,
    graph: w.graph, startForm: w.startForm, handBack: w.handBack,
  }
}

/** The designer (spec 7.7, 7.8): the board, the settings of a step, the check strip, the versions; for a team blueprint also where it is used. */
export function Designer() {
  const { id = '' } = useParams()
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const qc = useQueryClient()
  const detail = useQuery({ queryKey: orgKeys.blueprint(ws, id), queryFn: () => organizationApi.blueprint(id), retry: false })
  const [generation, setGeneration] = useState(0)
  const [notice, setNotice] = useState('')
  const [publishedHealth, setPublishedHealth] = useState<HealthWarning[] | undefined>()

  if (detail.isError) {
    if (detail.error instanceof ApiError && detail.error.status === 404) {
      return (
        <div className="page">
          <EmptyState icon={Workflow} title="This blueprint isn’t here"
            description="It may have been removed, or you may not be allowed to see it." />
          <p className="mt-3 text-center text-sm"><Link to="/blueprints" className="text-brand-700 underline dark:text-brand-300">Back to blueprints</Link></p>
        </div>
      )
    }
    return <div className="page"><LoadError what="this blueprint" onRetry={() => void detail.refetch()} /></div>
  }
  if (detail.isPending) {
    return <div className="page flex justify-center py-16" role="status"><Spinner /><span className="sr-only">Loading the blueprint</span></div>
  }
  return (
    <DesignerBody key={`${id}:${generation}`} detail={detail.data} notice={notice} initialHealth={publishedHealth}
      onReplace={(fresh, message) => {
        // Publishing answers with the health warnings too; they are shown, never treated as an error.
        const { health, ...rest } = (fresh ?? {}) as Partial<PublishResult>
        setPublishedHealth(fresh ? health ?? [] : undefined)
        if (fresh) {
          qc.setQueryData(orgKeys.blueprint(ws, id), rest)
          qc.setQueryData(orgKeys.health(ws, id), health ?? [])
        }
        setNotice(message ?? '')
        setGeneration(g => g + 1)
      }} />
  )
}

function DesignerBody({ detail, notice, initialHealth, onReplace }: {
  detail: BlueprintDetail; notice: string; initialHealth?: HealthWarning[]; onReplace: (fresh?: PublishResult, message?: string) => void
}) {
  const { summary } = detail
  const id = summary.id
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const orgName = snapshot?.activeWorkspace.name ?? 'this organization'
  const qc = useQueryClient()
  const navigate = useNavigate()
  const access = useOrgAccess()
  const wide = useWideScreen()
  const actions = useBlueprintActions()
  const { org, names } = useOrgChoices()

  const [initial] = useState(() => makeWorking(detail))
  const [graph, setGraph] = useState(initial.graph)
  const [startForm, setStartForm] = useState(initial.startForm)
  const [handBack, setHandBack] = useState(initial.handBack)
  const [details, setDetails] = useState(initial.details)
  const [selected, setSelected] = useState<string | null>(null)
  const source = detail.draft ?? detail.published
  const [report, setReport] = useState<CheckReport | null>(source?.checkReport ?? null)
  const [problem, setProblem] = useState('')
  const [archiving, setArchiving] = useState(false)
  const [discarding, setDiscarding] = useState(false)
  const [afterPublish, setAfterPublish] = useState(initialHealth !== undefined)
  const [trail, setTrail] = useState<{ order: Map<string, number>; current: string | null } | null>(null)
  const onCurrent = useCallback((r: DryRunResult | null, i: number | null) => {
    setTrail(r ? { order: trailOf(r.steps), current: i === null ? null : r.steps[i]?.nodeId ?? null } : null)
  }, [])

  const company = summary.kind !== 'team'
  const canEdit = summary.canEdit && summary.status !== 'archived' && access.can(company ? PERMISSIONS.BLUEPRINT_COMPANY_DESIGN : PERMISSIONS.BLUEPRINT_DESIGN)
  const canPublish = summary.canPublish && summary.status !== 'archived' && access.can(company ? PERMISSIONS.BLUEPRINT_COMPANY_DESIGN : PERMISSIONS.BLUEPRINT_PUBLISH)
  const readOnly = !canEdit

  // Taking a step off the route takes it out of every field's visibility, as one change.
  const onGraph = useCallback((g: BpGraph) => {
    setGraph(g)
    setStartForm(f => pruneVisibility(f, g))
    setHandBack(f => pruneVisibility(f, g))
  }, [])
  const history = useHistory<BpGraph>(graph, onGraph)

  const value = useMemo<Working>(() => (
    graph === initial.graph && startForm === initial.startForm && handBack === initial.handBack && details === initial.details
      ? initial : { graph, startForm, handBack, details }
  ), [graph, startForm, handBack, details, initial])

  const saver = useDraftSaver<Working>({
    value, initial, enabled: canEdit,
    save: async w => {
      const r = await organizationApi.saveBlueprintDraft(id, draftPayload(w, initial))
      setReport(r.report)
      qc.setQueryData<BlueprintDetail>(orgKeys.blueprint(ws, id), old => old ? { ...old, summary: { ...old.summary, hasDraft: true }, draft: r.draft } : old)
      void qc.invalidateQueries({ queryKey: orgKeys.blueprintLists(ws) })
      void qc.invalidateQueries({ queryKey: orgKeys.versions(ws, id) })
      setAfterPublish(false)
      void qc.invalidateQueries({ queryKey: orgKeys.health(ws, id) })
    },
  })

  const problems = problemsOf(report)
  const errors = errorsOf(problems)
  const stepProblems = useMemo(() => byStep(problems), [problems])
  const node = graph.nodes.find(n => n.id === selected)

  const teamList = useQuery({
    queryKey: orgKeys.blueprintList(ws, false), queryFn: () => organizationApi.blueprints(false), retry: false, enabled: canEdit,
  })
  const health = useQuery({
    queryKey: orgKeys.health(ws, id), queryFn: () => organizationApi.blueprintHealth(id), retry: false,
    enabled: !!source, initialData: initialHealth, staleTime: initialHealth ? 60_000 : 0,
  })
  const team = summary.kind === 'team'
  const teamUses = useTeamUses(id, team)
  const must = useMemo(() => contractFor(teamUses.uses, handBack), [teamUses.uses, handBack])

  const publish = async () => {
    setProblem('')
    if (!(await saver.flush())) return
    actions.publish.mutate(id, {
      onSuccess: fresh => {
        onReplace(fresh, `Published v${fresh.summary.currentVersion}. Jobs posted from now on run on it; running jobs stay on the version they started on.`)
      },
      onError: err => {
        const list = refusedProblems(err)
        if (list) setReport({ problems: list })
        else setProblem(errorText(err))
      },
    })
  }

  const discard = () => {
    actions.discard.mutate(id, {
      onSuccess: async () => {
        setDiscarding(false)
        await qc.refetchQueries({ queryKey: orgKeys.blueprint(ws, id) })
        onReplace(undefined, 'Draft discarded. The published version is back on the board.')
      },
    })
  }

  const head = (
    <>
      <header className="mb-4 flex flex-wrap items-start gap-3">
        <div className="min-w-0 flex-1">
          <Link to="/blueprints" className="mb-1 inline-flex items-center gap-1 text-xs text-gray-500 hover:text-gray-800 dark:text-gray-400 dark:hover:text-gray-200">
            <ArrowLeft className="h-3.5 w-3.5" aria-hidden="true" />Blueprints
          </Link>
          <h1 className="flex flex-wrap items-center gap-2 text-xl font-semibold tracking-tight text-gray-900 dark:text-gray-100">
            {details.name || summary.name}
            <Chip tone="brand">{team ? 'Team blueprint' : 'Company blueprint'}</Chip>
            {summary.status === 'archived' ? <Chip>Archived</Chip>
              : summary.currentVersion === null ? <Chip>Never published</Chip>
              : <Chip tone="good">v{summary.currentVersion} published</Chip>}
            {(summary.hasDraft || saver.state !== 'saved') && summary.status !== 'archived' && <Chip>Draft</Chip>}
          </h1>
          <p className="text-sm text-gray-500 dark:text-gray-400">
            {summary.ownerUnitName ? `Owned by ${summary.ownerUnitName}. ` : ''}Prefix <span className="font-mono">{details.numberPrefix}</span>. Wires are the route; dashed paths are send-backs.
          </p>
        </div>
        {wide && (canEdit || canPublish) && (
          <div className="flex flex-wrap items-center gap-2">
            {canEdit && summary.hasDraft && summary.currentVersion !== null && (
              <Button size="sm" variant="secondary" onClick={() => setDiscarding(true)}><Undo2 className="h-4 w-4" />Discard draft</Button>
            )}
            {canEdit && <Button size="sm" variant="secondary" onClick={() => setArchiving(true)}><Archive className="h-4 w-4" />Archive</Button>}
            {canPublish && (
              <Button size="sm" onClick={() => void publish()} loading={actions.publish.isPending}
                disabled={errors.length > 0 || saver.state === 'error'}
                title={errors.length > 0 ? 'Fix the errors in the check first' : undefined}>
                Publish{summary.currentVersion !== null ? ` v${summary.currentVersion + 1}` : ''}
              </Button>
            )}
          </div>
        )}
      </header>

      {notice && <p role="status" className="mb-3 rounded-lg bg-green-50 px-3 py-2 text-sm text-green-700 dark:bg-green-950/40 dark:text-green-300">{notice}</p>}
      {problem && <p role="alert" className="mb-3 rounded-lg bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950/40 dark:text-red-300">{problem}</p>}
      {readOnly && summary.status !== 'archived' && access.data && (
        <p role="note" className="mb-3 flex items-start gap-2 rounded-lg bg-gray-100 px-3 py-2 text-sm text-gray-700 dark:bg-gray-800 dark:text-gray-300">
          <Lock className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
          You can look at this blueprint but not change it. {askAnAdmin(orgName)}
        </p>
      )}
      {summary.status === 'archived' && (
        <p role="note" className="mb-3 flex items-start gap-2 rounded-lg bg-gray-100 px-3 py-2 text-sm text-gray-700 dark:bg-gray-800 dark:text-gray-300">
          <Lock className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />This blueprint is archived. It can be read but not changed, and no new job can start on it.
        </p>
      )}
    </>
  )

  const strip = (
    <CheckStrip problems={problems} graph={graph} checked={report !== null}
      save={canEdit && wide ? saver.state : undefined} saveError={saver.error ? errorText(saver.error) : undefined}
      refused={errors.length > 0} onGoTo={wide ? setSelected : undefined} />
  )
  const healthCard = (
    <HealthWarnings warnings={health.data} loading={health.isPending} error={health.isError} fromPublish={afterPublish}
      onRetry={() => void health.refetch()} />
  )
  const dryRun = (
    <DryRunSection blueprintId={id} version={value} onCurrent={onCurrent}
      beforeRun={canEdit ? saver.flush : undefined} />
  )

  const replay = canEdit
    ? <ReplaySection blueprintId={id} version={value} beforeRun={saver.flush} />
    : null

  const repeats = summary.currentVersion !== null
    ? <RepeatsCard blueprintId={id} startForm={detail.published?.startForm ?? []} published />
    : null

  if (!source) {
    return (
      <div className="page">
        {head}
        <EmptyState icon={Workflow} title="Not published yet" description="This blueprint has no published version for you to read. Its draft is only for people who may design it." />
      </div>
    )
  }

  if (!wide) {
    return (
      <div className="page space-y-4">
        {head}
        <RouteList graph={graph} names={names} />
        {strip}
        {healthCard}
        {dryRun}
        {team && <MustHandBackCard lines={must} hasUses={teamUses.uses.length > 0} />}
        {team && <UsedByCard uses={teamUses.uses} loading={teamUses.loading} error={teamUses.error} onRetry={teamUses.retry} />}
        <VersionsCard id={id} current={summary.currentVersion} />
      {repeats}
      </div>
    )
  }

  return (
    <div className="page space-y-4">
      {head}
      {strip}
      {healthCard}
      <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_24rem]">
        <BlueprintBoard graph={graph} history={history} names={names} selected={selected} onSelect={setSelected}
          problems={stepProblems} readOnly={readOnly} trail={trail} />
        {node
          ? <StepPanel key={node.id} node={node} graph={graph} startForm={startForm} handBack={handBack} org={org}
              teamBlueprints={teamList.data ?? []} problems={stepProblems.get(node.id)} readOnly={readOnly}
              onEdit={(next, key) => history.commit(next, key)} onStartForm={setStartForm} onHandBack={setHandBack} />
          : (
            <aside aria-label="Step settings" className="rounded-xl border border-dashed border-gray-300 p-4 text-sm text-gray-500 dark:border-gray-700 dark:text-gray-400">
              Click a step on the board to see its settings. Start holds the start form; Hand back holds what the poster receives.
            </aside>
          )}
      </div>
      {dryRun}
      {replay}
      {team && (
        <div className="grid gap-4 lg:grid-cols-2">
          <UsedByCard uses={teamUses.uses} loading={teamUses.loading} error={teamUses.error} onRetry={teamUses.retry} />
          <MustHandBackCard lines={must} hasUses={teamUses.uses.length > 0} />
        </div>
      )}
      <DetailsCard value={details} onChange={setDetails} org={org} readOnly={readOnly} />
      <VersionsCard id={id} current={summary.currentVersion} />
      {repeats}

      {archiving && (
        <Dialog open title={`Archive ${summary.name}?`} onClose={() => { setArchiving(false); actions.archive.reset() }}
          description="No new job can start on an archived blueprint. Jobs already running carry on.">
          {team && teamUses.uses.length > 0 && (
            <p className="mb-3 text-sm text-gray-600 dark:text-gray-400">
              Used by {teamUses.uses.map(u => `${u.blueprintName} v${u.version} (stage ${u.stage})`).join(', ')}.
            </p>
          )}
          {actions.archive.error && (
            <p role="alert" className="mb-3 rounded-lg bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950/40 dark:text-red-300">
              <b>Archive refused.</b> {errorText(actions.archive.error)}
            </p>
          )}
          <div className="flex justify-end gap-2">
            <Button variant="ghost" size="sm" onClick={() => { setArchiving(false); actions.archive.reset() }}>Cancel</Button>
            <Button variant="danger" size="sm" loading={actions.archive.isPending}
              onClick={() => actions.archive.mutate(id, { onSuccess: () => navigate('/blueprints') })}>Archive</Button>
          </div>
        </Dialog>
      )}
      {discarding && (
        <Dialog open title="Discard the draft?" onClose={() => setDiscarding(false)}
          description={`The draft changes go. The published version${summary.currentVersion !== null ? ` (v${summary.currentVersion})` : ''} stays as it is.`}>
          {actions.discard.error && <p role="alert" className="mb-3 text-sm text-red-500">{errorText(actions.discard.error)}</p>}
          <div className="flex justify-end gap-2">
            <Button variant="ghost" size="sm" onClick={() => setDiscarding(false)}>Keep the draft</Button>
            <Button variant="danger" size="sm" loading={actions.discard.isPending} onClick={discard}>Discard draft</Button>
          </div>
        </Dialog>
      )}
    </div>
  )
}

function Chip({ children, tone }: { children: React.ReactNode; tone?: 'good' | 'brand' }) {
  const cls = tone === 'good' ? 'bg-green-100 text-green-700 ring-green-500/20 dark:bg-green-900/30 dark:text-green-400'
    : tone === 'brand' ? 'bg-brand-50 text-brand-700 ring-brand-500/20 dark:bg-brand-900/30 dark:text-brand-300'
    : 'bg-gray-100 text-gray-700 ring-gray-500/20 dark:bg-gray-800 dark:text-gray-300'
  return <span className={`inline-flex items-center rounded-full px-2 py-0.5 text-xs font-medium ring-1 ring-inset ${cls}`}>{children}</span>
}
