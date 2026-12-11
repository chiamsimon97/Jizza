import { useQuery } from '@tanstack/react-query'
import { withWorkspace } from '@/components/layout/WorkspaceLinkGuard'
import { Link, useLocation, useParams } from 'react-router-dom'
import { AlertTriangle, ArrowLeft, Briefcase, Route, RotateCcw } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { LoadError } from '@/components/ui/EmptyState'
import { Spinner } from '@/components/ui/Spinner'
import { ApiError } from '@/lib/api'
import { PERMISSIONS } from '@/lib/permissions'
import { ActivitySection } from '@/organization/components/job/Activity'
import { ManageSection, ResendSection } from '@/organization/components/job/Manage'
import { BriefSection, ChildProgress, ConfidentialNote, RouteSection, WhatComesBack } from '@/organization/components/job/JobSections'
import { Callout, ClockChip, ConfidentialChip, LevelChip, PriorityChip, StatusChip } from '@/organization/components/job/parts'
import { AdhocToBlueprint } from '@/organization/components/job/AdhocToBlueprint'
import { ReportSection } from '@/organization/components/job/ReportSection'
import { StageActions } from '@/organization/components/job/StageActions'
import { NoPermission } from '@/organization/components/StatePanels'
import type { JobView } from '@/organization/jobTypes'
import { clockModel, isOpenStage, lateText, worstClock, workingDays } from '@/organization/model/clock'
import { closedText, dateText, levelHelp, sectionsFor, whenText, whyYouCanSee } from '@/organization/model/job'
import { useOrgClock } from '@/organization/useOrgClock'
import { orgKeys } from '@/organization/queryKeys'
import { useJobMutations } from '@/organization/useJobMutations'
import { useOrgAccess } from '@/organization/useOrgAccess'
import { useOrgChoices } from '@/organization/useOrgChoices'
import { useStageActions } from '@/organization/useStageActions'

/** The job page (spec 7.6): header, why you can see it, the route, what comes back, activity, and the actions that are yours. */
export function JobPage() {
  const { id = '' } = useParams()
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const orgName = snapshot?.activeWorkspace.name ?? 'this organization'
  const query = useQuery({ queryKey: orgKeys.job(ws, id), queryFn: () => organizationApi.job(id), retry: false })

  if (query.isPending) return <div className="page flex justify-center py-16" role="status"><Spinner /><span className="sr-only">Loading the job</span></div>
  if (query.isError) {
    // A job the person may not see answers 404, exactly as if it were not there.
    if (query.error instanceof ApiError && query.error.status === 404) {
      return (
        <div className="page">
          <BackLink />
          <NoPermission orgName={orgName} what="open this job" />
        </div>
      )
    }
    return <div className="page"><BackLink /><LoadError what="the job" onRetry={() => void query.refetch()} /></div>
  }
  return <JobBody view={query.data} />
}

function BackLink() {
  return (
    <Link to="/work/jobs" className="mb-3 inline-flex items-center gap-1 text-sm text-brand-600 hover:underline dark:text-brand-400">
      <ArrowLeft className="h-4 w-4" aria-hidden="true" />Jobs
    </Link>
  )
}

function JobBody({ view }: { view: JobView }) {
  const { data: snapshot } = useAuthorization()
  const access = useOrgAccess()
  const { org, tree, names } = useOrgChoices()
  const m = useJobMutations(view.id)
  const actions = useStageActions({ api: m.stageApi, onView: m.apply, onStale: m.stale })
  const filesFailed = (useLocation().state as { filesFailed?: number } | null)?.filesFailed
  const me = snapshot?.userId ?? ''
  const sections = sectionsFor(view.level)
  const isOwner = snapshot?.role === 'OWNER'
  const isPoster = view.poster.userId === me
  const canManage = access.can(PERMISSIONS.JOB_MANAGE_SCOPE)
  const clock = useOrgClock()
  const mine = view.stages.filter(s => s.actions.length > 0)
  const seat = view.poster.seatId ? names.seat(view.poster.seatId) : undefined
  const closed = closedText(view)
  const open = view.status === 'open'
  const waitingOnPoster = open && view.awaitingPoster
  const canResend = waitingOnPoster && view.jobActions.includes('resend')
  const openStages = view.stages.filter(s => isOpenStage(s.status))
  const soonest = [...openStages].filter(s => s.dueAt).sort((a, b) => Date.parse(a.dueAt!) - Date.parse(b.dueAt!))[0]
  const late = open ? lateText(view.estimate?.lateByWorkingDays) : null
  const units = org.units.filter(u => u.status === 'active').map(u => ({ id: u.id, name: u.name }))

  return (
    <div className="page space-y-4">
      <BackLink />
      <header className="space-y-2">
        <h1 className="text-2xl font-bold tracking-tight text-gray-900 dark:text-gray-100">{view.title}</h1>
        <div className="flex flex-wrap items-center gap-2">
          <StatusChip status={view.status === 'open' ? 'active' : view.status === 'done' ? 'done' : 'cancelled'}
            label={view.status === 'open' ? 'Open' : view.status === 'done' ? 'Done' : 'Cancelled'} />
          {view.confidential && <ConfidentialChip />}
          {/* Normal priority is the default, so only a different one is worth a chip. */}
          {view.priority !== 'normal' && <PriorityChip priority={view.priority} />}
          <LevelChip level={view.level} />
          {view.reworkCount > 0 && (
            <span className="inline-flex items-center gap-1 rounded-full bg-amber-100 px-2 py-0.5 text-xs font-medium text-amber-800 dark:bg-amber-900/30 dark:text-amber-300">
              <RotateCcw className="h-3.5 w-3.5" aria-hidden="true" />Sent back {view.reworkCount} time{view.reworkCount === 1 ? '' : 's'}
            </span>
          )}
          {open && (
            <ClockChip dueAt={soonest?.dueAt ?? null} clock={clock} showEmpty
              model={worstClock(openStages.map(s => clockModel({ enteredAt: s.enteredAt, dueAt: s.dueAt, status: s.status, now: clock.now, escalation: clock.escalation }))) ?? undefined} />
          )}
          <span className="text-sm text-gray-500 dark:text-gray-400">
            <Briefcase className="mr-1 inline h-4 w-4 align-[-3px]" aria-hidden="true" />
            {view.blueprint.name} · started{seat ? ` as ${seat.title}` : ''} by {view.poster.name}, {whenText(view.createdAt)}
            {view.wantedBy && <> · wanted by {dateText(view.wantedBy)}</>}
            <span className="ml-1 font-mono text-xs text-gray-400">{view.number}</span>
          </span>
        </div>
      </header>

      {filesFailed ? <Callout tone="warn" role="alert">The job was started, but {filesFailed} file{filesFailed === 1 ? '' : 's'} could not be added. Add {filesFailed === 1 ? 'it' : 'them'} again under Activity.</Callout> : null}
      {closed && <Callout tone={view.status === 'cancelled' ? 'bad' : 'info'} role="status">{closed}</Callout>}
      <ConfidentialNote view={view} canSee={sections.activity} />
      {actions.conflict && <Callout tone="warn" role="alert">{actions.conflict}</Callout>}
      {actions.error && <Callout tone="bad" role="alert">{actions.error}</Callout>}
      {waitingOnPoster && !canResend && (
        <Callout tone="warn" role="note">This job was sent back to Start. It is waiting for {view.poster.name} to amend the form and send it on.</Callout>
      )}
      {late && (
        <Callout tone="warn" icon={AlertTriangle} role="note">
          <span className="font-medium">{late}.</span>{view.wantedBy ? ` It is wanted by ${dateText(view.wantedBy)}.` : ''} This only warns; it changes nothing about who gets the work.
        </Callout>
      )}

      {/* Wide screens: the work on the left, what the job is and who can change it in a side panel. */}
      <div className="grid items-start gap-5 xl:grid-cols-[minmax(0,1fr)_400px]">
        <div className="min-w-0 space-y-4">
          {canResend && <ResendSection view={view} m={m} />}
          {open && mine.map(s => s.child
            ? (
              <section key={s.id} aria-label={`Your step: ${s.label}`} className="rounded-xl border border-brand-200 bg-brand-50/40 p-4 dark:border-brand-800 dark:bg-brand-900/10">
                <h2 className="font-semibold text-gray-900 dark:text-gray-100">Your stage: {s.label}</h2>
                <p className="text-sm text-gray-700 dark:text-gray-300">This step is being done as a sub-job. Follow it there; you have nothing to do here until it comes back.</p>
                <ChildProgress stage={s} linkTo={id => `/work/jobs/${id}`} />
              </section>
            )
            : <StageActions key={s.id} stage={s} view={view} busy={actions.busy} run={actions.run} units={units} clock={clock} />)}
          {open && sections.route && openStages.length > 0 && openStages.every(s => s.queued) && (
            <Callout role="note">Every open step is waiting in a shared queue. Someone with the right job title needs to claim it.</Callout>
          )}
          {sections.route && <RouteSection view={view} me={me} linkTo={id => `/work/jobs/${id}`} />}
          {!sections.route && view.parent && (
            <Callout role="note">
              Linked job you can see: <Link to={`/work/jobs/${view.parent.id}`} className="font-mono text-brand-600 hover:underline dark:text-brand-400">{view.parent.number}</Link> · {view.parent.title}
            </Callout>
          )}
          {sections.whatComesBack && (view.report ? <ReportSection view={view} /> : <WhatComesBack view={view} />)}
          {view.status === 'done' && view.blueprint.kind === 'adhoc' && view.level === 'full'
            && access.can(PERMISSIONS.BLUEPRINT_DESIGN) && <AdhocToBlueprint view={view} units={units} />}
          {sections.activity
            ? <ActivitySection view={view} m={m} />
            : <p className="text-sm text-gray-500 dark:text-gray-400">At {view.level} level, comments, files and checklists are not shown.</p>}
        </div>
        <aside className="space-y-4 xl:sticky xl:top-4" aria-label="About this job">
          <BriefSection view={view} teamName={id => names.unit(id)?.name} />
          {open && view.estimate && !late && (
            <Callout icon={Route} role="note">
              About {workingDays(view.estimate.workingDays)} left along the longest path{view.estimate.path.length > 0 ? `: ${view.estimate.path.join(', ')}` : ''}.
            </Callout>
          )}
          <ManageSection view={view} m={m} isPoster={isPoster} canManage={canManage} seats={org.seats} members={tree.data?.members ?? []} />
          <div className="space-y-1 px-1 text-xs text-gray-500 dark:text-gray-400">
            <p>You can see this because {whyYouCanSee(view, { userId: me, isOwner })}.{levelHelp(view.level) && ` ${levelHelp(view.level)}`}</p>
            <p>
              <Link to={withWorkspace(`/activity?job=${view.id}`, snapshot?.workspaces.find(w => w.type === 'PERSONAL')?.id)} className="text-brand-600 hover:underline dark:text-brand-400">What your agents did for this job</Link>
            </p>
          </div>
        </aside>
      </div>
    </div>
  )
}
