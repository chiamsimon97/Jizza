import { Link } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import {
  Activity, BarChart3, Blocks, Bot, Briefcase, BriefcaseBusiness, Building2, CheckCircle2, Clock, HeartPulse,
  Inbox, LayoutDashboard, Network, PlayCircle, Plug, ShieldCheck, TriangleAlert, Users, Wallet, Workflow,
} from 'lucide-react'
import { useAuthorization } from '@/auth/useAuthorization'
import { isOrganization } from '@/lib/account'
import { agentsApi } from '@/api/agents'
import { runsApi } from '@/api/runs'
import { appReachApi } from '@/api/appReach'
import { organizationApi } from '@/api/organization'
import { modulesApi } from '@/api/modules'
import { useWaitingForMe } from '@/components/home/WaitingForMe'
import { useAreaSwitches } from '@/pages/AreaPages'
import { moduleKeys, pageLink, useModulesEnabled } from '@/modules/hooks'
import {
  HomeHero, LiveRuns, Panel, RecentRuns, Shortcut, StatTile, TeamRows, WaitingRows, WeekChart, greeting, more, weekAgo,
} from '@/components/home/homeParts'
import type { AgentDto } from '@/types'

/**
 * Home (Blueprint 8.2 and 8.12): what is happening and what needs the person, using the whole width.
 * A hero that sends straight to Jizza, four headline numbers, then the lists behind them. Personal Home
 * for the Individual account, Organization Home for an organization. Every number opens its record.
 */
export function HomePage() {
  const { data: snapshot } = useAuthorization()
  return isOrganization(snapshot) ? <OrganizationHome name={snapshot?.activeWorkspace.name ?? 'Your organization'} /> : <PersonalHome />
}

const SHELL = 'mx-auto w-full max-w-[1600px] space-y-6 px-4 py-6 sm:px-6 lg:px-10 animate-fade-in-up'
const ACTIVE = ['RUNNING', 'WAITING', 'PAUSED_WAITING_INSTRUCTION'] as const

const plural = (n: number, one: string, many = `${one}s`) => `${n} ${n === 1 ? one : many}`

function useHomeData() {
  const agents = useQuery({ queryKey: ['agents'], queryFn: () => agentsApi.list() })
  const live = useQuery({
    queryKey: ['home', 'runs', 'active'],
    queryFn: () => runsApi.search({ statuses: [...ACTIVE], limit: 6 }),
    retry: false, refetchInterval: 15_000,
  })
  const week = useQuery({ queryKey: ['home', 'runs', 'week'], queryFn: () => runsApi.search({ from: weekAgo(), limit: 1 }), retry: false, refetchInterval: 60_000 })
  const recent = useQuery({ queryKey: ['home', 'runs', 'recent'], queryFn: () => runsApi.search({ statuses: ['DONE', 'FAILED'], limit: 4 }), retry: false })
  const apps = useQuery({ queryKey: ['app-reach'], queryFn: appReachApi.list, retry: false })
  const waiting = useWaitingForMe()
  return { agents, live, week, recent, apps, waiting }
}

function PersonalHome() {
  const { agents, live, week, recent, apps, waiting } = useHomeData()
  const areas = useAreaSwitches(true)
  const team = (agents.data ?? []).filter(a => (a.status ?? 'active') !== 'archived')
  const running = live.data?.total ?? live.data?.items.length ?? 0
  const stats = week.data?.stats
  const finished = stats?.byStatus?.DONE ?? 0
  const failed = stats?.byStatus?.FAILED ?? 0
  const appList = apps.data?.apps ?? []
  const broken = appList.filter(a => a.chosen === null)

  const summary = [
    waiting.items.length ? `${plural(waiting.items.length, 'thing')} ${waiting.items.length === 1 ? 'needs' : 'need'} you` : 'Nothing needs you right now',
    running ? `${plural(running, 'routine')} running` : null,
    team.length ? `${plural(team.filter(a => a.enabled).length, 'agent')} ready` : null,
  ].filter(Boolean).join(' · ')

  const suggestions = [
    'What needs me today?',
    ...(areas.money ? ['How is my portfolio doing?'] : []),
    ...(areas.health ? ['Log my blood pressure'] : []),
    ...(areas.work ? ['What are my deadlines this week?'] : []),
    'Plan my week',
  ].slice(0, 4)

  return (
    <div className={SHELL}>
      <HomeHero title={greeting()} summary={summary} suggestions={suggestions} agents={team} />

      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <StatTile to="/tasks/waiting" icon={Inbox} label="Waiting for you" value={waiting.items.length} tone={waiting.items.length ? 'amber' : 'emerald'}
          caption={waiting.items.length ? 'Approvals and questions' : 'You are all caught up'} />
        <StatTile to="/runs" icon={PlayCircle} label="Running now" value={running} tone="brand" live={running > 0}
          caption={running ? 'Routines going right now' : 'Nothing running'} />
        <StatTile to="/runs" icon={CheckCircle2} label="Finished this week" value={finished} tone="emerald"
          caption={failed ? `${plural(failed, 'run')} failed` : finished ? 'None failed' : 'No runs yet this week'} />
        <StatTile to="/settings/apps" icon={Plug} label="Apps connected" tone={broken.length ? 'red' : 'sky'}
          value={appList.length ? `${appList.length - broken.length}/${appList.length}` : '0'}
          caption={broken.length ? `${plural(broken.length, 'app')} not working` : appList.length ? 'All working' : 'Connect your first app'} />
      </div>

      <div className="grid grid-cols-1 gap-6 xl:grid-cols-12">
        <div className="flex flex-col gap-6 xl:col-span-8">
          <Panel title="Waiting for you" icon={Inbox} action={more('/tasks/waiting', 'See all')}>
            <WaitingRows items={waiting.items} loading={waiting.loading} />
          </Panel>
          <div className="grid flex-1 grid-cols-1 gap-6 lg:grid-cols-2">
            <Panel title="Routine runs, last 7 days" icon={BarChart3} action={more('/runs', 'History')}>
              <WeekChart page={week.data} />
            </Panel>
            <Panel title="Work in progress" icon={Activity} action={more('/runs', 'All runs')}>
              <LiveRuns items={live.data?.items ?? []} />
              {(recent.data?.items.length ?? 0) > 0 && (
                <>
                  <h3 className="mb-1 mt-4 text-xs font-semibold uppercase tracking-wide text-gray-500">Recently finished</h3>
                  <RecentRuns items={recent.data!.items} />
                </>
              )}
            </Panel>
          </div>
        </div>

        <div className="flex flex-col gap-6 xl:col-span-4">
          <Panel title="Your team" icon={Bot} action={more('/agents', 'Agents')} className="flex-1">
            <TeamRows agents={team} />
          </Panel>
          {broken.length > 0 && (
            <Panel title="Needs attention" icon={TriangleAlert} action={more('/settings/apps', 'Ways into apps')}>
              <ul className="space-y-2">
                {broken.map(a => (
                  <li key={a.key} className="flex items-center gap-3 rounded-xl bg-amber-50 px-3 py-2 text-sm text-amber-900 dark:bg-amber-950/40 dark:text-amber-200">
                    <TriangleAlert className="h-4 w-4 shrink-0 text-amber-600" aria-hidden />
                    {a.name}: not working right now
                  </li>
                ))}
              </ul>
            </Panel>
          )}
        </div>
      </div>

      <Places areas={areas} />
    </div>
  )
}

/** Health, Money, Work and the person's own pages, as big shortcuts; nothing shows when there are none. */
function Places({ areas }: { areas: { health: boolean; money: boolean; work: boolean } }) {
  const modulesOn = useModulesEnabled()
  const modules = useQuery({ queryKey: moduleKeys.list(), queryFn: () => modulesApi.list(), enabled: modulesOn, retry: false })
  // Your own pages (drafts too), then pages shared with you that have something published.
  const pages = [
    ...(modules.data?.mine ?? []).flatMap(m => m.pages.map(p => ({ m, p }))),
    ...(modules.data?.shared ?? []).flatMap(m => m.pages.filter(p => p.published).map(p => ({ m, p }))),
  ].slice(0, 4)
  const tiles = [
    ...(areas.health ? [<Shortcut key="h" to="/health" icon={HeartPulse} title="Health" caption="Vita keeps your readings and medicines" tone="red" />] : []),
    ...(areas.money ? [<Shortcut key="m" to="/money" icon={Wallet} title="Money" caption="Kai keeps your portfolio and spending" tone="emerald" />] : []),
    ...(areas.work ? [<Shortcut key="w" to="/career" icon={BriefcaseBusiness} title="Work" caption="Cato keeps your career record" tone="sky" />] : []),
    ...pages.map(({ m, p }) => <Shortcut key={`${m.id}:${p.slug}`} to={pageLink(m.id, p.slug)} icon={LayoutDashboard} title={p.title} caption={`${m.name} · ${m.agentName}`} tone="brand" />),
    ...(modulesOn ? [<Shortcut key="new" to="/pages" icon={Blocks} title="Build a page" caption="Describe it and Jizza builds it" tone="amber" />] : []),
  ]
  if (tiles.length === 0) return null
  return (
    <section>
      <h2 className="mb-3 font-semibold text-gray-900 dark:text-gray-100">Your places</h2>
      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3 2xl:grid-cols-4">{tiles}</div>
    </section>
  )
}

/**
 * Where Jobs wait, by stage (Blueprint 19, organization operations): open, past due and sent back,
 * with the median working time. Shown only to people who may see the organization's insights.
 */
function WhereJobsWait() {
  const { data, isError } = useQuery({ queryKey: ['home', 'org-insights'], queryFn: organizationApi.insights, retry: false })
  if (isError || !data || data.rows.length === 0) return null
  const rows = [...data.rows].sort((a, b) => b.pastDue - a.pastDue || b.open - a.open).slice(0, 6)
  const most = Math.max(1, ...rows.map(r => r.open))
  const hours = (m: number | null) => m == null ? '—' : m < 60 ? `${m} min` : `${Math.round(m / 6) / 10} h`
  return (
    <Panel title="Where Jobs wait" icon={Clock} action={more('/work/panel', 'Jobs panel')}>
      <table className="w-full text-sm">
        <thead>
          <tr className="text-left text-xs text-gray-500">
            <th className="py-1.5 font-medium">Stage</th><th className="w-1/4 font-medium">Open</th><th className="font-medium">Past due</th>
            <th className="font-medium">Sent back</th><th className="font-medium">Usual time</th>
          </tr>
        </thead>
        <tbody>
          {rows.map(r => (
            <tr key={`${r.blueprintId}:${r.stageId}`} className="border-t border-gray-100 dark:border-gray-800">
              <td className="py-2"><span className="text-gray-500">{r.blueprint} ›</span> {r.stage}</td>
              <td>
                <span className="flex items-center gap-2 pr-4">
                  <span className="h-1.5 flex-1 rounded-full bg-gray-100 dark:bg-gray-800" aria-hidden>
                    <span className="block h-full rounded-full bg-brand-500" style={{ width: `${(r.open / most) * 100}%`, minWidth: 4 }} />
                  </span>
                  <span className="w-6 text-right tabular-nums">{r.open}</span>
                </span>
              </td>
              <td className={`tabular-nums ${r.pastDue > 0 ? 'font-medium text-red-600' : ''}`}>{r.pastDue}</td>
              <td className="tabular-nums">{r.sentBack}</td>
              <td className="tabular-nums">{hours(r.medianWorkingMinutes)}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <p className="mt-2 text-xs text-gray-500">Last {data.windowDays} days. Stages, not people: nobody is scored.</p>
    </Panel>
  )
}

function OrganizationHome({ name }: { name: string }) {
  const jobs = useQuery({ queryKey: ['home', 'org-jobs'], queryFn: () => organizationApi.jobs({ status: 'open', limit: 8 }), retry: false })
  const agents = useQuery({ queryKey: ['agents'], queryFn: () => agentsApi.list() })
  const waiting = useWaitingForMe()
  const open = jobs.data?.items ?? []
  // A stage nobody holds ("queue" or "—") is where work stalls.
  const stalled = open.filter(j => j.stations.some(s => /·\s*(queue|—)$/.test(s)))
  const urgent = open.filter(j => j.priority === 'urgent')
  const team: AgentDto[] = (agents.data ?? []).filter(a => (a.status ?? 'active') !== 'archived')
  const summary = [
    waiting.items.length ? `${plural(waiting.items.length, 'thing')} ${waiting.items.length === 1 ? 'needs' : 'need'} you` : 'Nothing needs you right now',
    jobs.isError ? null : `${plural(open.length, 'open Job')}`,
    stalled.length ? `${stalled.length} waiting for someone` : null,
  ].filter(Boolean).join(' · ')

  return (
    <div className={SHELL}>
      <HomeHero title={name} badge="Organization" summary={summary} agents={team}
        suggestions={['Which Jobs are stuck?', 'Summarise this week for the team', 'Who is free to pick up work?']} />

      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <StatTile to="/notifications" icon={Inbox} label="Waiting for you" value={waiting.items.length} tone={waiting.items.length ? 'amber' : 'emerald'}
          caption={waiting.items.length ? 'Approvals and Job stages' : 'You are all caught up'} />
        <StatTile to="/work/jobs" icon={Briefcase} label="Open Jobs" value={jobs.isError ? '—' : open.length} tone="brand" caption="Moving through Blueprints" />
        <StatTile to="/work/jobs" icon={TriangleAlert} label="Urgent" value={urgent.length} tone={urgent.length ? 'red' : 'emerald'}
          caption={urgent.length ? 'Marked urgent' : 'Nothing urgent'} />
        <StatTile to="/work/panel" icon={Users} label="Nobody has picked up" value={stalled.length} tone={stalled.length ? 'amber' : 'sky'}
          caption={stalled.length ? 'Stages sitting in a queue' : 'Every stage has someone'} />
      </div>

      <div className="grid grid-cols-1 gap-6 xl:grid-cols-12">
        <div className="flex flex-col gap-6 xl:col-span-8">
          <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
            <Panel title="Waiting for you" icon={Inbox} action={more('/notifications', 'Inbox')}>
              <WaitingRows items={waiting.items} loading={waiting.loading} limit={5} />
            </Panel>
            {!jobs.isError && (
              <Panel title="Active Jobs" icon={Briefcase} action={more('/work/jobs', 'All Jobs')}>
                {open.length === 0
                  ? <p className="text-sm text-gray-500">No Jobs are open.</p>
                  : (
                    <ul className="-mx-2 space-y-0.5">
                      {open.map(j => (
                        <li key={j.id}>
                          <Link to={`/work/jobs/${j.id}`} className="block rounded-xl px-2 py-2 transition hover:bg-gray-50 dark:hover:bg-gray-800/60">
                            <span className="flex items-center gap-2 text-sm">
                              <span className="rounded bg-gray-100 px-1.5 py-0.5 font-mono text-xs text-gray-600 dark:bg-gray-800 dark:text-gray-300">{j.number}</span>
                              <span className="min-w-0 flex-1 truncate font-medium text-gray-900 dark:text-gray-100">{j.title}</span>
                              {j.priority === 'urgent' && <span className="rounded-full bg-red-50 px-2 py-0.5 text-xs font-medium text-red-700 dark:bg-red-950/50 dark:text-red-300">Urgent</span>}
                            </span>
                            {j.stations.length > 0 && <span className="mt-0.5 block truncate pl-1 text-xs text-gray-500">{j.stations.join(' · ')}</span>}
                          </Link>
                        </li>
                      ))}
                    </ul>
                  )}
              </Panel>
            )}
          </div>
          {stalled.length > 0 && (
            <Panel title="Waiting for someone to pick up" icon={TriangleAlert}>
              <ul className="grid grid-cols-1 gap-2 md:grid-cols-2">
                {stalled.map(j => (
                  <li key={j.id}>
                    <Link to={`/work/jobs/${j.id}`} className="flex items-center gap-2 rounded-xl bg-amber-50 px-3 py-2 text-sm text-amber-900 hover:underline dark:bg-amber-950/40 dark:text-amber-200">
                      <TriangleAlert className="h-4 w-4 shrink-0 text-amber-600" aria-hidden />
                      <span className="truncate">{j.number} · {j.title}</span>
                    </Link>
                  </li>
                ))}
              </ul>
            </Panel>
          )}
          <WhereJobsWait />
        </div>

        <div className="flex flex-col gap-6 xl:col-span-4">
          <Panel title="Run the organization" icon={Building2}>
            <div className="grid grid-cols-2 gap-2">
              {[
                { to: '/members', icon: Users, label: 'Members' },
                { to: '/people/chart', icon: Network, label: 'Org chart' },
                { to: '/blueprints', icon: Workflow, label: 'Blueprints' },
                { to: '/organization/guardrails', icon: ShieldCheck, label: 'Limits' },
                { to: '/organization/agent-templates', icon: Bot, label: 'Shared agents' },
                { to: '/pages', icon: LayoutDashboard, label: 'Pages' },
              ].map(l => (
                <Link key={l.to} to={l.to} className="flex items-center gap-2 rounded-xl border border-gray-200 px-3 py-2.5 text-sm font-medium text-gray-800 transition hover:border-brand-300 hover:bg-brand-50 hover:text-brand-700 dark:border-gray-800 dark:text-gray-200 dark:hover:border-brand-700 dark:hover:bg-brand-950/40">
                  <l.icon className="h-4 w-4 text-brand-600 dark:text-brand-400" aria-hidden />{l.label}
                </Link>
              ))}
            </div>
          </Panel>
          <Panel title="Your agents" icon={Bot} action={more('/agents', 'Agents')} className="flex-1">
            <TeamRows agents={team} limit={5} />
          </Panel>
        </div>
      </div>
    </div>
  )
}
