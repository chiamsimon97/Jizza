import { Link } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { ArrowRight, Bot, Briefcase, Home, MessageSquare, PlayCircle, TriangleAlert } from 'lucide-react'
import { useAuthorization } from '@/auth/useAuthorization'
import { isOrganization } from '@/lib/account'
import { agentsApi } from '@/api/agents'
import { runsApi } from '@/api/runs'
import { appReachApi } from '@/api/appReach'
import { organizationApi } from '@/api/organization'
import { PageHeader } from '@/components/ui/PageHeader'
import { Card } from '@/components/ui/Card'
import { Badge } from '@/components/ui/Badge'
import { Button } from '@/components/ui/Button'
import { WaitingList } from '@/components/home/WaitingForMe'

function greeting(now = new Date()): string {
  const h = now.getHours()
  return h < 12 ? 'Good morning' : h < 17 ? 'Good afternoon' : 'Good evening'
}

/**
 * Home (Blueprint 8.2 and 8.12): what is happening and what needs the person. A Personal Home for the
 * Individual account, an Organization Home for an organization. No scores or decorative charts: every
 * line links to the record behind it.
 */
export function HomePage() {
  const { data: snapshot } = useAuthorization()
  return isOrganization(snapshot) ? <OrganizationHome name={snapshot?.activeWorkspace.name ?? 'Your organization'} /> : <PersonalHome />
}

function Section({ title, children, action }: { title: string; children: React.ReactNode; action?: React.ReactNode }) {
  return (
    <Card padding="lg">
      <div className="mb-2 flex items-baseline justify-between gap-2">
        <h2 className="font-semibold text-gray-900 dark:text-gray-100">{title}</h2>
        {action}
      </div>
      {children}
    </Card>
  )
}

const more = (to: string, label: string) => (
  <Link to={to} className="text-sm text-brand-600 hover:underline dark:text-brand-400">{label}</Link>
)

function PersonalHome() {
  return (
    <div className="page">
      <PageHeader icon={Home} title={greeting()} description="Here is what your Jizza and its team are doing, and what needs you." />
      <div className="grid max-w-5xl grid-cols-1 gap-4 lg:grid-cols-2">
        <Card padding="lg" className="lg:col-span-2">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div>
              <h2 className="font-semibold text-gray-900 dark:text-gray-100">Tell Jizza what you need</h2>
              <p className="text-sm text-gray-500">Jizza picks the right specialist, shows the plan, and asks before anything you have not allowed.</p>
            </div>
            <Link to="/chat"><Button><MessageSquare className="h-4 w-4" />Open chat</Button></Link>
          </div>
        </Card>
        <Section title="Waiting for you" action={more('/tasks/waiting', 'All')}>
          <WaitingList limit={5} />
        </Section>
        <ActiveWork />
        <Team />
        <NeedsAttention />
      </div>
    </div>
  )
}

function ActiveWork() {
  const running = useQuery({
    queryKey: ['home', 'runs', 'active'],
    queryFn: () => runsApi.search({ statuses: ['RUNNING', 'WAITING', 'PAUSED_WAITING_INSTRUCTION'], limit: 5 }),
    retry: false, refetchInterval: 30_000,
  })
  const done = useQuery({ queryKey: ['home', 'runs', 'done'], queryFn: () => runsApi.search({ statuses: ['DONE'], limit: 3 }), retry: false })
  const items = running.data?.items ?? []
  return (
    <Section title="Work in progress" action={more('/runs', 'All runs')}>
      {items.length === 0
        ? <p className="text-sm text-gray-600 dark:text-gray-400">Nothing is running right now.</p>
        : (
          <ul className="space-y-1.5">
            {items.map(r => (
              <li key={r.id} className="flex items-center gap-2 text-sm">
                <PlayCircle className="h-4 w-4 shrink-0 text-brand-600" aria-hidden />
                <Link to={`/runs?run=${r.id}`} className="min-w-0 flex-1 truncate hover:underline">{r.workflowName}</Link>
                <Badge variant={r.status === 'RUNNING' ? 'info' : 'warning'}>{r.status === 'RUNNING' ? 'Running' : 'Waiting'}</Badge>
              </li>
            ))}
          </ul>
        )}
      {(done.data?.items.length ?? 0) > 0 && (
        <>
          <h3 className="mt-3 text-xs font-semibold uppercase tracking-wide text-gray-500">Recently finished</h3>
          <ul className="mt-1 space-y-1">
            {done.data!.items.map(r => (
              <li key={r.id} className="truncate text-sm"><Link to={`/runs?run=${r.id}`} className="hover:underline">{r.workflowName}</Link></li>
            ))}
          </ul>
        </>
      )}
    </Section>
  )
}

function Team() {
  const { data } = useQuery({ queryKey: ['agents'], queryFn: () => agentsApi.list() })
  const agents = data ?? []
  return (
    <Section title="Your team" action={more('/agents', 'Agents')}>
      <ul className="space-y-1.5">
        {agents.slice(0, 6).map(a => (
          <li key={a.id} className="flex items-center gap-2 text-sm">
            <Bot className="h-4 w-4 shrink-0 text-gray-500" aria-hidden />
            <Link to={`/agents/${a.id}`} className="min-w-0 flex-1 truncate hover:underline">{a.name}</Link>
            {a.orchestrator ? <Badge variant="info">Jizza</Badge>
              : a.status === 'draft' ? <Badge>Draft</Badge>
                : !a.enabled ? <Badge variant="warning">Paused</Badge> : null}
          </li>
        ))}
      </ul>
      {agents.length > 6 && <p className="mt-1 text-xs text-gray-500">and {agents.length - 6} more</p>}
    </Section>
  )
}

/** Shown only when something needs fixing: an app with no way in that works. */
function NeedsAttention() {
  const { data } = useQuery({ queryKey: ['app-reach'], queryFn: appReachApi.list, retry: false })
  const broken = (data?.apps ?? []).filter(a => a.chosen === null)
  if (broken.length === 0) return null
  return (
    <Section title="Needs attention" action={more('/settings/apps', 'Ways into apps')}>
      <ul className="space-y-1.5">
        {broken.map(a => (
          <li key={a.key} className="flex items-center gap-2 text-sm">
            <TriangleAlert className="h-4 w-4 shrink-0 text-amber-600" aria-hidden />
            {a.name}: not working right now
          </li>
        ))}
      </ul>
    </Section>
  )
}

/**
 * Where Jobs wait, by stage (Blueprint 19, organization operations): open, past due and sent back,
 * with the median working time. Shown only to people who may see the organization's insights.
 */
function WhereJobsWait() {
  const { data, isError } = useQuery({ queryKey: ['home', 'org-insights'], queryFn: organizationApi.insights, retry: false })
  if (isError || !data || data.rows.length === 0) return null
  const rows = [...data.rows].sort((a, b) => b.pastDue - a.pastDue || b.open - a.open).slice(0, 5)
  const hours = (m: number | null) => m == null ? '—' : m < 60 ? `${m} min` : `${Math.round(m / 6) / 10} h`
  return (
    <Section title="Where Jobs wait" action={more('/work/panel', 'Jobs panel')}>
      <table className="w-full text-sm">
        <thead>
          <tr className="text-left text-xs text-gray-500">
            <th className="py-1 font-medium">Stage</th><th className="font-medium">Open</th><th className="font-medium">Past due</th>
            <th className="font-medium">Sent back</th><th className="font-medium">Usual time</th>
          </tr>
        </thead>
        <tbody>
          {rows.map(r => (
            <tr key={`${r.blueprintId}:${r.stageId}`} className="border-t border-gray-100 dark:border-gray-800">
              <td className="py-1.5"><span className="text-gray-500">{r.blueprint} ›</span> {r.stage}</td>
              <td className="tabular-nums">{r.open}</td>
              <td className={`tabular-nums ${r.pastDue > 0 ? 'text-red-600' : ''}`}>{r.pastDue}</td>
              <td className="tabular-nums">{r.sentBack}</td>
              <td className="tabular-nums">{hours(r.medianWorkingMinutes)}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <p className="mt-1 text-xs text-gray-500">Last {data.windowDays} days. Stages, not people: nobody is scored.</p>
    </Section>
  )
}

function OrganizationHome({ name }: { name: string }) {
  const jobs = useQuery({ queryKey: ['home', 'org-jobs'], queryFn: () => organizationApi.jobs({ status: 'open', limit: 8 }), retry: false })
  const open = jobs.data?.items ?? []
  // A stage nobody holds ("queue" or "—") is where work stalls.
  const stalled = open.filter(j => j.stations.some(s => /·\s*(queue|—)$/.test(s)))
  return (
    <div className="page">
      <PageHeader icon={Home} title={name} description="The organization's work right now, and what is waiting on you." />
      <div className="grid max-w-5xl grid-cols-1 gap-4 lg:grid-cols-2">
        <Section title="Waiting for you" action={more('/notifications', 'Inbox')}>
          <WaitingList limit={5} />
        </Section>
        {!jobs.isError && (
          <Section title="Active Jobs" action={more('/work/jobs', 'All Jobs')}>
            {open.length === 0
              ? <p className="text-sm text-gray-600 dark:text-gray-400">No Jobs are open.</p>
              : (
                <ul className="space-y-2">
                  {open.map(j => (
                    <li key={j.id} className="text-sm">
                      <Link to={`/work/jobs/${j.id}`} className="flex items-center gap-2 hover:underline">
                        <Briefcase className="h-4 w-4 shrink-0 text-gray-500" aria-hidden />
                        <span className="font-mono text-xs text-gray-500">{j.number}</span>
                        <span className="min-w-0 flex-1 truncate">{j.title}</span>
                        {j.priority === 'urgent' && <Badge variant="danger">Urgent</Badge>}
                      </Link>
                      {j.stations.length > 0 && <p className="ml-6 truncate text-xs text-gray-500">{j.stations.join(' · ')}</p>}
                    </li>
                  ))}
                </ul>
              )}
          </Section>
        )}
        {stalled.length > 0 && (
          <Section title="Waiting for someone to pick up">
            <ul className="space-y-1.5">
              {stalled.map(j => (
                <li key={j.id} className="flex items-center gap-2 text-sm">
                  <TriangleAlert className="h-4 w-4 shrink-0 text-amber-600" aria-hidden />
                  <Link to={`/work/jobs/${j.id}`} className="truncate hover:underline">{j.number} · {j.title}</Link>
                </li>
              ))}
            </ul>
          </Section>
        )}
        <WhereJobsWait />
        <Card padding="lg">
          <h2 className="font-semibold text-gray-900 dark:text-gray-100">Run the organization</h2>
          <ul className="mt-2 space-y-1.5 text-sm">
            <li><Link to="/members" className="inline-flex items-center gap-1 text-brand-600 hover:underline dark:text-brand-400">Members <ArrowRight className="h-3.5 w-3.5" /></Link></li>
            <li><Link to="/organization/guardrails" className="inline-flex items-center gap-1 text-brand-600 hover:underline dark:text-brand-400">Organization limits <ArrowRight className="h-3.5 w-3.5" /></Link></li>
          </ul>
        </Card>
      </div>
    </div>
  )
}
