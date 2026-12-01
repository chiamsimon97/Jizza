import { useState } from 'react'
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
import { PERMISSIONS } from '@/lib/permissions'
import { ConfidentialChip, PriorityChip, StatusChip } from '@/organization/components/job/parts'
import { askAnAdmin, ViewingAs } from '@/organization/components/StatePanels'
import type { JobFilter, JobSummary } from '@/organization/jobTypes'
import { dateText, stationParts, whereWorkWaits } from '@/organization/model/job'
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

function JobRow({ job }: { job: JobSummary }) {
  const sentBack = job.reworkCount > 0
  return (
    <li>
      <Link to={`/work/jobs/${job.id}`} className="block rounded-xl border border-gray-200 bg-white p-3 transition-colors hover:border-brand-300 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-500 dark:border-gray-800 dark:bg-gray-900 dark:hover:border-brand-700">
        <div className="flex flex-wrap items-center gap-2">
          <span className="font-mono text-sm font-semibold text-gray-700 dark:text-gray-300">{job.number}</span>
          {job.confidential && <ConfidentialChip />}
          {job.status !== 'open' && <StatusChip status={job.status === 'done' ? 'done' : 'cancelled'} label={job.status === 'done' ? 'Done' : 'Cancelled'} />}
          <PriorityChip priority={job.priority} />
          {sentBack && (
            <span className="inline-flex items-center gap-1 rounded-full bg-amber-100 px-2 py-0.5 text-xs font-medium text-amber-800 dark:bg-amber-900/30 dark:text-amber-300">
              <RotateCcw className="h-3.5 w-3.5" aria-hidden="true" />Sent back {job.reworkCount} time{job.reworkCount === 1 ? '' : 's'}
            </span>
          )}
        </div>
        <p className="mt-1 text-sm font-semibold text-gray-900 dark:text-gray-100">{job.title}</p>
        <p className="text-xs text-gray-600 dark:text-gray-400">
          {job.blueprintName ?? 'Blueprint'} · posted by {job.postedByName}{job.wantedBy ? ` · wanted by ${dateText(job.wantedBy)}` : ''}
        </p>
        {job.status === 'open' && job.stations.length > 0 && (
          <ul className="mt-1.5 space-y-0.5 text-xs text-gray-700 dark:text-gray-300">
            {job.stations.map((s, i) => {
              const { stage, who } = stationParts(s)
              return (
                <li key={`${s}-${i}`} className="flex items-center gap-1">
                  {who === 'queue' ? <Users className="h-3.5 w-3.5" aria-hidden="true" /> : null}
                  <span className="font-medium">{stage}</span>{who && <> · {who === 'queue' ? 'in the team queue' : who === '—' ? 'nobody assigned yet' : who}</>}
                </li>
              )
            })}
          </ul>
        )}
      </Link>
    </li>
  )
}

/** "Where work waits": for each stage that has open jobs, how many wait, how many sit in a queue, how many were sent back. */
function WhereWorkWaits() {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const orgName = snapshot?.activeWorkspace.name ?? 'this organization'
  const access = useOrgAccess()
  const allowed = access.can(PERMISSIONS.ORG_INSIGHTS_VIEW)
  const q = useQuery({
    queryKey: orgKeys.jobList(ws, { status: 'open', waits: true }),
    queryFn: () => organizationApi.jobs({ status: 'open', limit: 100 }),
    enabled: allowed,
    retry: false,
  })
  return (
    <section aria-label="Where work waits" className="mt-8">
      <h2 className="font-semibold text-gray-900 dark:text-gray-100">Where work waits</h2>
      {!access.data && access.isPending ? <Spinner /> : !allowed ? (
        <p className="mt-1 flex items-start gap-1.5 text-sm text-gray-600 dark:text-gray-400">
          <Lock className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />You can’t see where work waits. {askAnAdmin(orgName)}
        </p>
      ) : q.isError ? <LoadError what="where work waits" onRetry={() => void q.refetch()} />
        : q.isPending ? <div className="py-4" role="status"><Spinner /></div>
          : (() => {
            const rows = whereWorkWaits(q.data.items)
            return rows.length === 0 ? <p className="mt-1 text-sm text-gray-600 dark:text-gray-400">Nothing is waiting anywhere right now.</p> : (
              <>
                <p className="mb-2 text-xs text-gray-500 dark:text-gray-400">
                  Open stages, counted from the jobs you can see{q.data.items.length >= 100 ? ' (the first 100)' : ''}. Confidential jobs you are not on are left out. Median times and past-due counts come with the clocks.
                </p>
                <div className="overflow-x-auto">
                  <table className="w-full min-w-[30rem] text-left text-sm">
                    <caption className="sr-only">Open stages by stage and blueprint</caption>
                    <thead className="text-xs text-gray-500 dark:text-gray-400">
                      <tr><th scope="col" className="py-1 pr-3 font-medium">Stage</th><th scope="col" className="py-1 pr-3 font-medium">Blueprint</th>
                        <th scope="col" className="py-1 pr-3 font-medium">Waiting</th><th scope="col" className="py-1 pr-3 font-medium">In a queue</th><th scope="col" className="py-1 font-medium">Sent back</th></tr>
                    </thead>
                    <tbody>
                      {rows.map(r => (
                        <tr key={`${r.blueprint}-${r.stage}`} className="border-t border-gray-100 dark:border-gray-800">
                          <th scope="row" className="py-1.5 pr-3 font-medium text-gray-900 dark:text-gray-100">{r.stage}</th>
                          <td className="py-1.5 pr-3 text-gray-700 dark:text-gray-300">{r.blueprint}</td>
                          <td className="py-1.5 pr-3 font-mono">{r.waiting}</td>
                          <td className="py-1.5 pr-3 font-mono">{r.inQueue}</td>
                          <td className="py-1.5 font-mono">{r.sentBack}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </>
            )
          })()}
    </section>
  )
}

/**
 * The Blueprint panel in list form, and the Jobs list (spec 7.4): open jobs with filters (blueprint, mine, status), and,
 * on the panel, where work waits. Jobs a person sees only in brief are not listed.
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
  const [search, setSearch] = useState('')
  const [q, setQ] = useState('')
  const [offset, setOffset] = useState(0)

  const filter: JobFilter = { status, blueprintId: blueprintId || undefined, mine, q: q || undefined, limit: PAGE, offset }
  const filtered = status !== 'open' || !!blueprintId || mine || !!q
  const list = useQuery({ queryKey: orgKeys.jobList(ws, filter), queryFn: () => organizationApi.jobs(filter), retry: false })
  const blueprints = useQuery({ queryKey: orgKeys.blueprintList(ws, false), queryFn: () => organizationApi.blueprints(false), retry: false })
  const canPost = access.can(PERMISSIONS.JOB_POST) && (blueprints.data ? startable(blueprints.data).length > 0 : true)

  const reset = (fn: () => void) => { fn(); setOffset(0) }
  const seatless = access.data && access.data.seats.length === 0 && snapshot?.role !== 'OWNER'

  return (
    <div className="page">
      <PageHeader icon={Briefcase} title={panel ? 'Blueprint panel' : 'Jobs'}
        description={panel ? `The work moving through ${orgName}.` : `Every job you can see at ${orgName}.`}
        actions={canPost && <Button size="sm" onClick={() => navigate('/work/post')}><Plus className="h-4 w-4" />Post a job</Button>} />
      <ViewingAs access={access.data} />

      <form role="search" className="mb-4 flex flex-wrap items-end gap-3" onSubmit={e => { e.preventDefault(); reset(() => setQ(search.trim())) }}>
        <div className="flex min-w-[10rem] flex-col gap-1">
          <label htmlFor="jobs-blueprint" className="text-xs font-medium text-gray-600 dark:text-gray-400">Blueprint</label>
          <select id="jobs-blueprint" className={fieldClass} value={blueprintId} onChange={e => reset(() => setBlueprintId(e.target.value))}>
            <option value="">All</option>
            {(blueprints.data ?? []).filter(b => b.status !== 'archived').map(b => <option key={b.id} value={b.id}>{b.name}</option>)}
          </select>
        </div>
        <div className="flex flex-col gap-1">
          <label htmlFor="jobs-status" className="text-xs font-medium text-gray-600 dark:text-gray-400">Status</label>
          <select id="jobs-status" className={fieldClass} value={status} onChange={e => reset(() => setStatus(e.target.value as JobFilter['status']))}>
            {STATUSES.map(s => <option key={s.value} value={s.value}>{s.label}</option>)}
          </select>
        </div>
        <label className="flex items-center gap-2 pb-2 text-sm text-gray-700 dark:text-gray-300">
          <input type="checkbox" className="h-4 w-4 rounded border-gray-300 text-brand-600" checked={mine} onChange={e => reset(() => setMine(e.target.checked))} />
          Mine
        </label>
        {!panel && (
          <div className="flex min-w-[10rem] flex-1 flex-col gap-1">
            <label htmlFor="jobs-search" className="text-xs font-medium text-gray-600 dark:text-gray-400">Search</label>
            <div className="flex gap-2">
              <input id="jobs-search" type="search" className={fieldClass} value={search} onChange={e => setSearch(e.target.value)} placeholder="Title or number" />
              <Button type="submit" size="sm" variant="secondary" aria-label="Search"><Search className="h-4 w-4" /></Button>
            </div>
          </div>
        )}
      </form>
      <p className="mb-3 text-xs text-gray-500 dark:text-gray-400">
        Jobs you can see in full or at progress level. Jobs you can only see in brief are not listed; they appear as a link on the job you do see.
      </p>

      {list.isError ? <LoadError what="jobs" onRetry={() => void list.refetch()} />
        : list.isPending ? <div className="flex justify-center py-12" role="status"><Spinner /><span className="sr-only">Loading jobs</span></div>
          : list.data.items.length === 0 ? (
            filtered ? <EmptyState icon={Search} title="No job matches these filters" description="Change a filter, or clear them to see everything you can see." />
              : seatless ? <EmptyState icon={Users} title="A member with no seat yet" description={`You can see the org chart. Jobs come from seats: ask an Admin of ${orgName} to seat you.`} />
                : blueprints.data && blueprints.data.length === 0
                  ? <EmptyState icon={Workflow} title="No blueprints yet" description={`Jobs follow a blueprint. Install a template or draw the first one. ${askAnAdmin(orgName)}`} />
                  : <EmptyState icon={Briefcase} title="No jobs yet" description="Post the first job." action={canPost ? { label: 'Post a job', onClick: () => navigate('/work/post') } : undefined} />
          ) : (
            <>
              <ul className="space-y-2" aria-label="Jobs">{list.data.items.map(j => <JobRow key={j.id} job={j} />)}</ul>
              {(offset > 0 || list.data.items.length >= PAGE) && (
                <div className="mt-3 flex gap-2">
                  <Button size="sm" variant="secondary" disabled={offset === 0} onClick={() => setOffset(Math.max(0, offset - PAGE))}>Newer</Button>
                  <Button size="sm" variant="secondary" disabled={list.data.items.length < PAGE} onClick={() => setOffset(offset + PAGE)}>Older</Button>
                </div>
              )}
            </>
          )}

      {panel && <WhereWorkWaits />}
    </div>
  )
}
