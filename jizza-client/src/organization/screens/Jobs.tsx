import { useMemo, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Link, useNavigate } from 'react-router-dom'
import { Briefcase, Lock, Plus, RotateCcw, Search, Users, Workflow } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { Button } from '@/components/ui/Button'
import { EmptyState, LoadError } from '@/components/ui/EmptyState'
import { PageHeader } from '@/components/ui/PageHeader'
import { fieldClass } from '@/components/ui/SlideOver'
import { Spinner } from '@/components/ui/Spinner'
import { Avatar, Eyebrow, NumberTile, Pill, Segmented, SidePanel, StepBars } from '@/components/ui/blocks'
import { PERMISSIONS } from '@/lib/permissions'
import { MetroMap } from '@/organization/components/MetroMap'
import { askAnAdmin, ViewingAs } from '@/organization/components/StatePanels'
import { WhereWorkWaits } from '@/organization/components/WhereWorkWaits'
import { HowWorkReachedApps } from '@/organization/components/HowWorkReachedApps'
import type { JobFilter, JobSummary } from '@/organization/jobTypes'
import type { OrgPanel, PanelDot, PanelLine } from '@/organization/panelTypes'
import { dateText, stationParts } from '@/organization/model/job'
import { columnsOf } from '@/organization/model/metro'
import { startable } from '@/organization/model/post'
import { orgKeys } from '@/organization/queryKeys'
import { useOrgAccess } from '@/organization/useOrgAccess'

const PAGE = 50
const STATUSES: { value: JobFilter['status']; label: string }[] = [
  { value: 'open', label: 'Open' },
  { value: 'done', label: 'Done' },
  { value: 'cancelled', label: 'Cancelled' },
  { value: 'all', label: 'All' },
]

/** Where a job is on its route, from the panel the server cut for this person: which step of how many, who has it, and its clock. */
export interface JobProgress { line: PanelLine; dot: PanelDot; step: number; total: number; late: boolean }

export function progressByJob(panel: OrgPanel | undefined, now = Date.now()): Map<string, JobProgress> {
  const out = new Map<string, JobProgress>()
  for (const line of panel?.lines ?? []) {
    const stations = line.stations.filter(s => !s.older)
    const col = columnsOf(stations)
    const order = [...new Set([...col.values()])].sort((a, b) => a - b)
    for (const dot of line.jobs) {
      const c = col.get(dot.stationId)
      const step = c === undefined ? 0 : order.indexOf(c)
      const late = dot.clock === 'past_due' || (!!dot.dueAt && Date.parse(dot.dueAt) < now)
      const prev = out.get(dot.jobId)
      // A job open at two steps side by side shows the furthest one.
      if (!prev || step > prev.step) out.set(dot.jobId, { line, dot, step, total: Math.max(order.length, 1), late })
    }
  }
  return out
}

const isLateDate = (wantedBy: string | null) => !!wantedBy && Date.parse(`${wantedBy.slice(0, 10)}T23:59:59`) < Date.now()

function JobRow({ job, progress, active, onPreview }: { job: JobSummary; progress?: JobProgress; active: boolean; onPreview: () => void }) {
  const sentBack = job.reworkCount > 0
  const first = job.stations[0] ? stationParts(job.stations[0]) : null
  const who = progress?.dot.holder ?? (first?.who && first.who !== '—' && first.who !== 'queue' ? first.who : null)
  const queued = progress?.dot.queued || first?.who === 'queue'
  const stage = first?.stage ?? (job.status === 'done' ? 'Done' : job.status === 'cancelled' ? 'Cancelled' : '')
  const late = progress?.late || (job.status === 'open' && isLateDate(job.wantedBy))
  return (
    <li>
      <Link to={`/work/jobs/${job.id}`} onMouseEnter={onPreview} onFocus={onPreview}
        className={`grid grid-cols-1 items-center gap-x-4 gap-y-2 border-t border-gray-100 px-4 py-3 text-sm transition-colors first:border-t-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-brand-500 dark:border-gray-800 md:grid-cols-[minmax(0,2fr)_minmax(0,1.8fr)_minmax(0,1fr)_7rem] ${active
          ? 'bg-brand-50/70 shadow-[inset_3px_0_0_rgb(var(--brand-600))] dark:bg-brand-500/10' : 'hover:bg-gray-50 dark:hover:bg-gray-800/50'}`}>
        <span className="min-w-0">
          <span className="block truncate font-semibold text-gray-900 dark:text-gray-100">{job.title}</span>
          <span className="mt-0.5 flex flex-wrap items-center gap-1.5 text-xs text-gray-500 dark:text-gray-400">
            {(job.priority === 'urgent' || job.priority === 'high') && <Pill tone="bad">{job.priority === 'urgent' ? 'Urgent' : 'High'}</Pill>}
            {job.confidential && <Pill className="bg-gray-900 text-white dark:bg-gray-100 dark:text-gray-900"><Lock className="h-3 w-3" aria-hidden="true" />Confidential</Pill>}
            {sentBack && <Pill tone="warn"><RotateCcw className="h-3 w-3" aria-hidden="true" />Sent back {job.reworkCount}×</Pill>}
            <span>{job.blueprintName ?? 'Blueprint'} · {job.number}</span>
          </span>
        </span>
        <span className="flex min-w-0 items-center gap-2">
          {job.status === 'open' && progress
            ? <StepBars total={progress.total} done={progress.step} current={late ? 'late' : 'now'} />
            : job.status === 'done' ? <Pill tone="ok">Done</Pill> : job.status === 'cancelled' ? <Pill>Cancelled</Pill> : null}
          {job.status === 'open' && (
            <span className={`truncate text-xs font-medium ${late ? 'text-bad' : 'text-gray-700 dark:text-gray-300'}`}>
              {stage}{progress ? ` · ${progress.step + 1} of ${progress.total}` : ''}{late ? ' · late' : ''}
            </span>
          )}
        </span>
        <span className="flex min-w-0 items-center gap-2 text-gray-800 dark:text-gray-200">
          {job.status === 'open' && (who
            ? <><Avatar name={who} size="xs" /><span className="truncate">{who}</span></>
            : queued ? <><Users className="h-4 w-4 text-gray-400" aria-hidden="true" /><span className="truncate text-gray-600 dark:text-gray-400">Shared queue</span></>
              : <span className="text-gray-500 dark:text-gray-400">Nobody yet</span>)}
        </span>
        <span className={`text-sm ${late ? 'font-semibold text-bad' : 'text-gray-700 dark:text-gray-300'}`}>{job.wantedBy ? dateText(job.wantedBy) : '—'}</span>
      </Link>
    </li>
  )
}

/** The job under the pointer or focus: where it is on its route, who has it now, and a way in. */
function JobPreview({ job, progress }: { job: JobSummary; progress?: JobProgress }) {
  const stations = progress ? progress.line.stations.filter(s => !s.older) : []
  const col = columnsOf(stations)
  const steps = [...stations].sort((a, b) => (col.get(a.id) ?? 0) - (col.get(b.id) ?? 0))
  const now = progress ? steps.findIndex(s => s.id === progress.dot.stationId) : -1
  const first = job.stations[0] ? stationParts(job.stations[0]) : null
  const who = progress?.dot.holder ?? (first?.who && first.who !== '—' && first.who !== 'queue' ? first.who : null)
  return (
    <SidePanel label={`${job.title} preview`}>
      <div>
        <div className="flex flex-wrap items-center gap-1.5">
          {(job.priority === 'urgent' || job.priority === 'high') && <Pill tone="bad">{job.priority === 'urgent' ? 'Urgent' : 'High priority'}</Pill>}
          <Pill tone={job.status === 'open' ? (progress?.late ? 'bad' : 'brand') : job.status === 'done' ? 'ok' : 'neutral'}>
            {job.status === 'open' ? (progress?.late ? 'Late' : 'Moving') : job.status === 'done' ? 'Done' : 'Cancelled'}
          </Pill>
          <span className="ml-auto font-mono text-xs text-gray-500 dark:text-gray-400">{job.number}</span>
        </div>
        <h2 className="mt-2 text-lg font-bold leading-snug tracking-tight text-gray-900 dark:text-gray-50">{job.title}</h2>
        <p className="mt-1 text-[0.8rem] text-gray-600 dark:text-gray-400">
          {job.blueprintName ?? 'Blueprint'} · started by {job.postedByName}{job.wantedBy ? ` · wanted by ${dateText(job.wantedBy)}` : ''}
        </p>
      </div>
      {job.status === 'open' && (
        <div className="flex items-center gap-3 rounded-2xl bg-brand-50/70 p-3.5 dark:bg-brand-500/10">
          {who ? <Avatar name={who} size="lg" /> : <span className="grid h-11 w-11 place-items-center rounded-full bg-white text-gray-500 dark:bg-gray-800"><Users className="h-5 w-5" aria-hidden="true" /></span>}
          <div className="min-w-0">
            <p className="text-xs text-gray-600 dark:text-gray-400">Now with</p>
            <p className="truncate font-bold text-gray-900 dark:text-gray-100">{who ?? (first?.who === 'queue' ? 'The shared queue' : 'Nobody yet')}</p>
            {first && <p className="truncate text-[0.8rem] text-gray-600 dark:text-gray-400">{first.stage}{progress?.dot.dueAt ? ` · due ${dateText(progress.dot.dueAt)}` : ''}</p>}
          </div>
        </div>
      )}
      {steps.length > 0 && (
        <div>
          <Eyebrow className="mb-2">Route</Eyebrow>
          <ol className="flex flex-col">
            {steps.map((s, i) => {
              const state = i < now ? 'done' : i === now ? 'now' : 'next'
              return (
                <li key={s.id} className="flex gap-3">
                  <span className="flex flex-col items-center">
                    <span className={`grid h-6 w-6 shrink-0 place-items-center rounded-full text-[11px] font-bold ${state === 'done' ? 'bg-ok text-white' : state === 'now' ? (progress?.late ? 'bg-bad text-white' : 'bg-brand-600 text-white') : 'border-2 border-gray-300 text-gray-500 dark:border-gray-600'}`}>
                      {state === 'done' ? '✓' : i + 1}
                    </span>
                    {i < steps.length - 1 && <span aria-hidden="true" className={`min-h-3 w-0.5 flex-1 ${state === 'done' ? 'bg-ok' : 'bg-gray-200 dark:bg-gray-700'}`} />}
                  </span>
                  <p className={`pb-2.5 text-sm ${state === 'now' ? 'font-bold text-brand-700 dark:text-brand-300' : state === 'done' ? 'text-gray-800 dark:text-gray-200' : 'text-gray-500 dark:text-gray-400'}`}>
                    {s.label}{state === 'now' ? ', now' : ''}
                  </p>
                </li>
              )
            })}
          </ol>
        </div>
      )}
      <div className="flex flex-wrap gap-1.5 border-t border-gray-100 pt-4 dark:border-gray-800">
        <Link to={`/work/jobs/${job.id}`} className="inline-flex items-center rounded-lg bg-brand-600 px-3 py-1.5 text-sm font-semibold text-white hover:bg-brand-700">Open job</Link>
      </div>
    </SidePanel>
  )
}

type Quick = 'none' | 'mine' | 'late'

/**
 * Jobs (spec 7.4, redesign 2026-12): numbers that filter at the top, then every job with where it is on its route,
 * who has it and when it is due; the job under the pointer is explained beside the list. On the overview tab the
 * flow view (the metro map), where work waits and how it reached apps come too. Jobs seen only in brief are not listed.
 */
export function Jobs({ panel = false }: { panel?: boolean }) {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const orgName = snapshot?.activeWorkspace.name ?? 'this organization'
  const navigate = useNavigate()
  const access = useOrgAccess()
  const [status, setStatus] = useState<JobFilter['status']>('open')
  const [blueprintId, setBlueprintId] = useState('')
  const [mine, setMine] = useState(false)
  const [quick, setQuick] = useState<Quick>('none')
  const [search, setSearch] = useState('')
  const [q, setQ] = useState('')
  const [offset, setOffset] = useState(0)
  const [mode, setMode] = useState<'list' | 'flow'>('list')
  const [previewId, setPreviewId] = useState<string | null>(null)

  const filter: JobFilter = { status, blueprintId: blueprintId || undefined, mine, q: q || undefined, limit: PAGE, offset }
  const filtered = status !== 'open' || !!blueprintId || mine || !!q || quick === 'late'
  const list = useQuery({ queryKey: orgKeys.jobList(ws, filter), queryFn: () => organizationApi.jobs(filter), retry: false })
  const mineOpen = useQuery({ queryKey: orgKeys.jobList(ws, { status: 'open', mine: true, limit: PAGE, offset: 0 }), queryFn: () => organizationApi.jobs({ status: 'open', mine: true, limit: PAGE, offset: 0 }), retry: false })
  const blueprints = useQuery({ queryKey: orgKeys.blueprintList(ws, false), queryFn: () => organizationApi.blueprints(false), retry: false })
  const metro = useQuery({ queryKey: orgKeys.panel(ws), queryFn: organizationApi.panel, retry: false, refetchInterval: 60_000 })
  const progress = useMemo(() => progressByJob(metro.data), [metro.data])
  const canPost = access.can(PERMISSIONS.JOB_POST) && (blueprints.data ? startable(blueprints.data).length > 0 : true)

  const reset = (fn: () => void) => { fn(); setOffset(0) }
  const seatless = access.data && access.data.seats.length === 0 && snapshot?.role !== 'OWNER'
  // Late by its step's clock (from the panel) or past the date it was wanted by (from the list).
  const lateIds = new Set([...progress.entries()].filter(([, p]) => p.late).map(([id]) => id))
  for (const j of list.data?.items ?? []) if (j.status === 'open' && isLateDate(j.wantedBy)) lateIds.add(j.id)
  const lateCount = lateIds.size
  const items = (list.data?.items ?? []).filter(j => quick !== 'late' || progress.get(j.id)?.late || (j.status === 'open' && isLateDate(j.wantedBy)))
  const preview = items.find(j => j.id === previewId) ?? items[0]
  const plusIfFull = (n: number) => (n >= PAGE ? `${PAGE}+` : n)

  const pick = (k: Quick | 'open') => reset(() => {
    setQuick(k === 'open' ? 'none' : k)
    setMine(k === 'mine')
    setStatus('open')
  })

  return (
    <div className="page">
      <PageHeader icon={Briefcase} title={panel ? 'Jobs overview' : 'Jobs'}
        badges={<ViewingAs access={access.data} />}
        description={panel ? `How work is flowing through ${orgName}, and where it waits.` : `Every piece of work moving through ${orgName}: where it is now, and who has it.`}
        actions={canPost && <Button size="sm" onClick={() => navigate('/work/post')}><Plus className="h-4 w-4" />Start a job</Button>} />

      <div className="mb-4 grid grid-cols-2 gap-3 lg:grid-cols-4">
        <NumberTile value={mineOpen.data ? plusIfFull(mineOpen.data.items.length) : '–'} label="With you" sub="Jobs at a step you hold" active={mine && quick === 'mine'} onClick={() => pick('mine')} tone={(mineOpen.data?.items.length ?? 0) > 0 ? 'warn' : 'neutral'} />
        <NumberTile value={metro.data ? metro.data.openJobs : list.data && status === 'open' && !filtered ? plusIfFull(list.data.items.length) : '–'} label="Open"
          sub={metro.data ? `across ${metro.data.lines.filter(l => l.jobs.length > 0).length} blueprints` : undefined} active={status === 'open' && !filtered} onClick={() => pick('open')} />
        <NumberTile value={metro.data ? lateCount : '–'} label="Late" sub={lateCount > 0 ? 'Past their step time or wanted-by date' : 'Nothing is late'} tone={lateCount > 0 ? 'bad' : 'ok'} active={quick === 'late'} onClick={() => pick('late')} />
        <NumberTile value="✓" label="Done" sub="Finished jobs" tone="ok" active={status === 'done' && !mine && quick === 'none'} onClick={() => reset(() => { setQuick('none'); setMine(false); setStatus('done') })} />
      </div>

      <form role="search" className="mb-4 flex flex-wrap items-center gap-2" onSubmit={e => { e.preventDefault(); reset(() => setQ(search.trim())) }}>
        <label htmlFor="jobs-search" className="sr-only">Search</label>
        <div className="flex min-w-[14rem] flex-1 items-center gap-2 sm:max-w-sm">
          <input id="jobs-search" type="search" className={fieldClass} value={search} onChange={e => setSearch(e.target.value)} placeholder="Find a job by name or number" />
          <Button type="submit" size="sm" variant="secondary" aria-label="Search"><Search className="h-4 w-4" /></Button>
        </div>
        <label htmlFor="jobs-blueprint" className="sr-only">Blueprint</label>
        <select id="jobs-blueprint" className={`${fieldClass.replace('w-full ', '')} w-auto`} value={blueprintId} onChange={e => reset(() => setBlueprintId(e.target.value))}>
          <option value="">All blueprints</option>
          {(blueprints.data ?? []).filter(b => b.status !== 'archived').map(b => <option key={b.id} value={b.id}>{b.name}</option>)}
        </select>
        <label htmlFor="jobs-status" className="sr-only">Status</label>
        <select id="jobs-status" className={`${fieldClass.replace('w-full ', '')} w-auto`} value={status} onChange={e => reset(() => setStatus(e.target.value as JobFilter['status']))}>
          {STATUSES.map(s => <option key={s.value} value={s.value}>{s.label}</option>)}
        </select>
        <label className="flex items-center gap-2 rounded-lg border border-gray-200 bg-white px-3 py-2 text-sm font-medium text-gray-700 dark:border-gray-700 dark:bg-gray-900 dark:text-gray-300">
          <input type="checkbox" className="h-4 w-4 rounded border-gray-300 text-brand-600" checked={mine} onChange={e => reset(() => { setMine(e.target.checked); setQuick('none') })} />
          Only mine
        </label>
        {(filtered || quick !== 'none') && (
          <Button type="button" size="sm" variant="ghost" onClick={() => reset(() => { setStatus('open'); setBlueprintId(''); setMine(false); setQuick('none'); setQ(''); setSearch('') })}>Clear</Button>
        )}
        <span className="flex-1" />
        {panel && <Segmented label="View" options={[{ id: 'list', label: 'List' }, { id: 'flow', label: 'Flow' }]} value={mode} onChange={setMode} />}
      </form>

      {panel && mode === 'flow' ? (
        <section aria-label="Flow" className="rounded-[20px] border border-gray-200 bg-white p-5 dark:border-gray-800 dark:bg-gray-900">
          <p className="mb-3 text-sm text-gray-600 dark:text-gray-400">
            Each blueprint is a line and each stop is a step. A dot is an open job; click one to open it.
          </p>
          {metro.isError ? <LoadError what="the flow" onRetry={() => void metro.refetch()} />
            : metro.isPending ? <div className="flex justify-center py-8" role="status"><Spinner /><span className="sr-only">Loading the flow</span></div>
              : metro.data.lines.length === 0 ? <p className="text-sm text-gray-600 dark:text-gray-400">No blueprint is in use yet, so there is no line to draw.</p>
                : <MetroMap lines={metro.data.lines} canDryRun={access.can(PERMISSIONS.BLUEPRINT_VIEW)} onOpenJob={id => navigate(`/work/jobs/${id}`)} />}
          {metro.data?.truncated && <p className="mt-2 text-xs text-gray-500 dark:text-gray-400">Only the most recent open jobs are drawn. Switch to List for the rest.</p>}
        </section>
      ) : list.isError ? <LoadError what="jobs" onRetry={() => void list.refetch()} />
        : list.isPending ? <div className="flex justify-center py-12" role="status"><Spinner /><span className="sr-only">Loading jobs</span></div>
          : items.length === 0 ? (
            filtered ? <EmptyState icon={Search} title="No job matches these filters" description="Change a filter, or press Clear to see every job you can see." />
              : seatless ? <EmptyState icon={Users} title="No role here yet" description={`Jobs come to the roles people hold. Ask an Admin of ${orgName} to give you one.`} />
                : blueprints.data && blueprints.data.length === 0
                  ? <EmptyState icon={Workflow} title="No blueprints yet" description={`A job follows a blueprint, the route a kind of work takes. Install a ready-made one or draw the first. ${askAnAdmin(orgName)}`} />
                  : <EmptyState icon={Briefcase} title="No jobs yet" description={'A job is one piece of work that follows a blueprint, like "Onboard Meera". Start one and Jizza routes it to the right people.'}
                    action={canPost ? { label: 'Start a job', onClick: () => navigate('/work/post') } : undefined} />
          ) : (
            <div className="flex flex-col gap-5 xl:flex-row xl:items-start">
              <div className="min-w-0 flex-1 overflow-hidden rounded-2xl border border-gray-200 bg-white dark:border-gray-800 dark:bg-gray-900">
                <div aria-hidden="true" className="hidden grid-cols-[minmax(0,2fr)_minmax(0,1.8fr)_minmax(0,1fr)_7rem] gap-x-4 bg-gray-50 px-4 py-2.5 text-[11.5px] font-bold uppercase tracking-[0.06em] text-gray-500 dark:bg-gray-800/60 dark:text-gray-400 md:grid">
                  <span>Job</span><span>Progress</span><span>With</span><span>Due</span>
                </div>
                <ul aria-label="Jobs">
                  {items.map(j => <JobRow key={j.id} job={j} progress={progress.get(j.id)} active={preview?.id === j.id} onPreview={() => setPreviewId(j.id)} />)}
                </ul>
                {(offset > 0 || (list.data?.items.length ?? 0) >= PAGE) && (
                  <div className="flex gap-2 border-t border-gray-100 px-4 py-3 dark:border-gray-800">
                    <Button size="sm" variant="secondary" disabled={offset === 0} onClick={() => setOffset(Math.max(0, offset - PAGE))}>Newer</Button>
                    <Button size="sm" variant="secondary" disabled={(list.data?.items.length ?? 0) < PAGE} onClick={() => setOffset(offset + PAGE)}>Older</Button>
                  </div>
                )}
              </div>
              {preview && <div className="hidden xl:block"><JobPreview job={preview} progress={progress.get(preview.id)} /></div>}
            </div>
          )}

      {panel && <div className="mt-6 grid grid-cols-1 gap-5 2xl:grid-cols-2"><WhereWorkWaits /><HowWorkReachedApps /></div>}
    </div>
  )
}
