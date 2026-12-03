import { useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useNavigate } from 'react-router-dom'
import { Building2, Check, CheckCircle2, ExternalLink, Play, Plane, UserCheck, Users } from 'lucide-react'
import { meApi } from '@/api/me'
import { myStageApi, orgWorkApi } from '@/api/orgWork'
import { applySnapshot } from '@/auth/useSwitchAccount'
import { useAuthorization } from '@/auth/useAuthorization'
import { Button } from '@/components/ui/Button'
import { EmptyState, LoadError } from '@/components/ui/EmptyState'
import { SlideOver } from '@/components/ui/SlideOver'
import { Spinner } from '@/components/ui/Spinner'
import { BriefSection, ChildProgress } from '@/organization/components/job/JobSections'
import { Callout, ClockChip, ConfidentialChip, PriorityChip, StageBadge, StatusChip } from '@/organization/components/job/parts'
import { StageActions } from '@/organization/components/job/StageActions'
import type { JobView, WorkItem } from '@/organization/jobTypes'
import { groupWork, seatLine, type AccountGroup, type WorkCard } from '@/organization/model/work'
import { workKeys } from '@/organization/queryKeys'
import { errorText } from '@/organization/useOrgActions'
import { useMyWork } from '@/organization/useMyWork'
import { useStageActions } from '@/organization/useStageActions'

/** The account chip: its initial, its name, and the person's seat there, so two accounts with one name can be told apart. */
function AccountHeading({ group }: { group: AccountGroup }) {
  const { data: snapshot } = useAuthorization()
  const navigate = useNavigate()
  const qc = useQueryClient()
  const isOrg = snapshot?.workspaces.find(w => w.id === group.workspaceId)?.type === 'ORGANIZATION'
  // The leave preview is the organization's to give, so the dialog opens in that account's org chart.
  const away = useMutation({
    mutationFn: () => meApi.switchWorkspace(group.workspaceId),
    onSuccess: next => { applySnapshot(qc, next); navigate('/people/chart?away=me') },
  })
  return (
    <div className="flex items-center gap-3">
      <span aria-hidden="true" className="grid h-9 w-9 shrink-0 place-items-center rounded-lg bg-brand-100 font-semibold text-brand-700 dark:bg-brand-900/40 dark:text-brand-200">{group.initial}</span>
      <div className="min-w-0">
        <h2 className="truncate font-semibold text-gray-900 dark:text-gray-100">{group.label}</h2>
        <p className="truncate text-xs text-gray-600 dark:text-gray-400">{seatLine(group)}</p>
      </div>
      {isOrg && group.seatTitle && (
        <Button size="sm" variant="ghost" className="ml-auto shrink-0" loading={away.isPending} aria-label={`Set my out of office in ${group.label}`} onClick={() => away.mutate()}>
          <Plane className="h-4 w-4" />Out of office
        </Button>
      )}
    </div>
  )
}

/** Refreshes the list and, for a changed stage, the job the side panel shows. */
function useRefresh() {
  const qc = useQueryClient()
  return {
    list: () => qc.invalidateQueries({ queryKey: workKeys.list }),
    jobs: () => qc.invalidateQueries({ queryKey: [...workKeys.all, 'job'] }),
    set: (workspaceId: string, view: JobView) => qc.setQueryData(workKeys.job(workspaceId, view.id), view),
  }
}

/** One open stage: what it is, how urgent, and the actions that need no form; the rest opens the side panel. */
function Card({ card, group, onOpen }: { card: WorkCard; group: AccountGroup; onOpen: (c: WorkCard) => void }) {
  const refresh = useRefresh()
  const api = useMemo(() => myStageApi(card.workspaceId), [card.workspaceId])
  const actions = useStageActions({
    api,
    onView: v => { refresh.set(card.workspaceId, v); void refresh.list() },
    onStale: () => { void refresh.list(); void refresh.jobs() },
  })
  const waiting = card.status === 'waiting'
  return (
    <li aria-label={`${card.jobNumber} ${card.stage}`} className="rounded-xl border border-gray-200 bg-white p-3 dark:border-gray-800 dark:bg-gray-900">
      <div className="flex flex-wrap items-center gap-2">
        <span className="font-mono text-sm font-semibold text-gray-800 dark:text-gray-200">{card.jobNumber}</span>
        <span className="text-xs text-gray-600 dark:text-gray-400">· {group.label}</span>
        {card.gate && <span className="rounded-full bg-gray-100 px-2 py-0.5 text-xs font-medium text-gray-700 dark:bg-gray-800 dark:text-gray-300">Approval step</span>}
        <StatusChip status={card.status} />
        {(card.priority === 'high' || card.priority === 'urgent') && <PriorityChip priority={card.priority} />}
        <StageBadge badge={card.badge} />
        <ClockChip dueAt={card.dueAt} enteredAt={card.enteredAt} status={card.status} showEmpty />
      </div>
      <p className="mt-1.5 text-sm font-semibold text-gray-900 dark:text-gray-100">{card.jobTitle}</p>
      <p className="text-xs text-gray-600 dark:text-gray-400">
        {card.stage} {card.gate ? 'approval step' : 'step'}
        {card.claimable && <> · <Users className="inline h-3.5 w-3.5" aria-hidden="true" /> From a shared queue</>}
      </p>
      {actions.conflict && <div className="mt-2"><Callout tone="warn" role="alert">{actions.conflict}</Callout></div>}
      {actions.error && <div className="mt-2"><Callout tone="bad" role="alert">{actions.error}</Callout></div>}
      <div className="mt-2 flex flex-wrap gap-2">
        {card.claimable ? (
          <Button size="sm" loading={actions.busy} onClick={() => actions.run(a => a.claim(card.runId))}><UserCheck className="h-4 w-4" />Claim</Button>
        ) : card.gate ? (
          <>
            <Button size="sm" loading={actions.busy} onClick={() => actions.run(a => a.decide(card.runId, 'approved', ''))}><Check className="h-4 w-4" />Approve</Button>
            <Button size="sm" variant="secondary" onClick={() => onOpen(card)}>Send back</Button>
          </>
        ) : (
          <>
            {waiting
              ? <Button size="sm" variant="secondary" loading={actions.busy} onClick={() => actions.run(a => a.start(card.runId))}><Play className="h-4 w-4" />Start</Button>
              : <span className="inline-flex items-center gap-1 text-xs text-gray-600 dark:text-gray-400"><CheckCircle2 className="h-4 w-4" aria-hidden="true" />Started</span>}
            <Button size="sm" onClick={() => onOpen(card)}>Hand back</Button>
          </>
        )}
        <Button size="sm" variant="ghost" onClick={() => onOpen(card)}>{card.claimable || card.gate ? 'Open' : 'More'}</Button>
      </div>
    </li>
  )
}

/** The side panel: the brief, the person's own stage and its returns form, without leaving the Individual account. */
function JobPanel({ item, group, onClose }: { item: WorkItem; group: AccountGroup | undefined; onClose: () => void }) {
  const { data: snapshot } = useAuthorization()
  const navigate = useNavigate()
  const qc = useQueryClient()
  const refresh = useRefresh()
  const key = workKeys.job(item.workspaceId, item.jobId)
  const job = useQuery({ queryKey: key, queryFn: () => orgWorkApi.job(item.workspaceId, item.jobId), retry: false })
  const api = useMemo(() => myStageApi(item.workspaceId), [item.workspaceId])
  const actions = useStageActions({
    api,
    onView: v => { qc.setQueryData(key, v); void refresh.list() },
    onStale: () => { void job.refetch(); void refresh.list() },
  })
  const accountType = snapshot?.workspaces.find(w => w.id === item.workspaceId)?.type
  const open = useMutation({
    mutationFn: () => meApi.switchWorkspace(item.workspaceId),
    onSuccess: next => { applySnapshot(qc, next); navigate(`/work/jobs/${item.jobId}`, { replace: true }) },
  })
  const name = group?.label ?? 'the organization'
  const view = job.data
  const mine = view?.stages.filter(s => s.actions.length > 0) ?? []

  return (
    <SlideOver open title={`${item.jobNumber} · ${name}`} description={item.jobTitle} onClose={onClose}
      footer={accountType === 'ORGANIZATION'
        ? <Button variant="secondary" size="sm" loading={open.isPending} onClick={() => open.mutate()}><ExternalLink className="h-4 w-4" />Open in {name}</Button>
        : undefined}>
      {job.isPending ? <div className="flex justify-center py-10" role="status"><Spinner /><span className="sr-only">Loading the job</span></div>
        : job.isError ? <LoadError what="the job" onRetry={() => void job.refetch()} />
          : (
            <div className="space-y-4">
              <div className="flex flex-wrap items-center gap-2">
                {view!.confidential && <ConfidentialChip />}
                <PriorityChip priority={view!.priority} />
                <span className="text-xs text-gray-600 dark:text-gray-400">{view!.blueprint.name} v{view!.blueprint.version}</span>
              </div>
              {actions.conflict && <Callout tone="warn" role="alert">{actions.conflict}</Callout>}
              {actions.error && <Callout tone="bad" role="alert">{actions.error}</Callout>}
              {open.error && <Callout tone="bad" role="alert">{errorText(open.error)}</Callout>}
              {view!.status !== 'open' && <Callout role="status">This job is {view!.status === 'done' ? 'done' : 'cancelled'}.</Callout>}
              {view!.status === 'open' && mine.length === 0 && (
                <Callout icon={CheckCircle2} role="status">
                  Nothing is left for you to do on this job. Your stage was handed back, sent back, or moved on.
                </Callout>
              )}
              {view!.status === 'open' && mine.map(s => (
                <div key={s.id}>
                  <h3 className="mb-1.5 text-sm font-semibold text-gray-900 dark:text-gray-100">Your stage: {s.label}</h3>
                  {s.child
                    ? <ChildProgress stage={s} />
                    : <StageActions stage={s} view={view!} busy={actions.busy} run={actions.run} compact />}
                </div>
              ))}
              <BriefSection view={view!} />
            </div>
          )}
    </SlideOver>
  )
}

/**
 * My work (spec 2.10, 7.9), a tab of Tasks in the Individual account: every open stage the person holds across all
 * their shared accounts, grouped by account, soonest due first. It calls only `/api/me/org-work`, so nothing needs the
 * active account to change.
 */
export function MyWork() {
  const work = useMyWork()
  const [selected, setSelected] = useState<WorkCard | null>(null)
  const groups = useMemo(() => groupWork(work.data), [work.data])

  if (work.statusLoading || (work.enabled && work.isPending)) {
    return <div className="flex justify-center py-12" role="status"><Spinner /><span className="sr-only">Loading My work</span></div>
  }
  if (work.isError) return <LoadError what="My work" onRetry={() => void work.refetch()} />
  if (!work.enabled) return null
  const cards = groups.reduce((n, g) => n + g.cards.length, 0)

  return (
    <div>
      <p className="mb-4 text-sm text-gray-600 dark:text-gray-400">
        Every open stage assigned to you, across all your shared accounts, soonest due first. You can do it all here: a card opens the job in a side panel.
      </p>
      {cards === 0
        ? <EmptyState icon={Building2} title="Nothing is waiting for you" description="New steps assigned to you show up here." />
        : (
          <div className="space-y-6">
            {groups.map(g => (
              <section key={g.workspaceId} aria-label={`${g.label}: ${g.cards.length} open`} className="space-y-2">
                <AccountHeading group={g} />
                <ul className="space-y-2">{g.cards.map(c => <Card key={c.runId} card={c} group={g} onOpen={setSelected} />)}</ul>
              </section>
            ))}
          </div>
        )}
      {selected && <JobPanel key={selected.runId} item={selected} group={groups.find(g => g.workspaceId === selected.workspaceId)} onClose={() => setSelected(null)} />}
    </div>
  )
}
