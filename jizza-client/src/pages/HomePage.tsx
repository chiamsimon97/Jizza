import { Link } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { Blocks, BriefcaseBusiness, HeartPulse, LayoutDashboard, Plus, Wallet } from 'lucide-react'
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
  HomeCard, HomeHero, LiveRuns, NeedsYou, RecentRuns, Shortcut, TeamRows, WeekChart, greeting, more, weekAgo,
} from '@/components/home/homeParts'
import { NumberTile } from '@/components/ui/blocks'
import { routeOf } from '@/organization/screens/Blueprints'
import { orgKeys } from '@/organization/queryKeys'
import { useBlueprintsEnabled } from '@/organization/useBlueprintsEnabled'
import { useOrgAccess } from '@/organization/useOrgAccess'
import type { PanelLine } from '@/organization/panelTypes'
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

const SHELL = 'mx-auto w-full max-w-[1680px] space-y-[18px] px-4 pt-6 pb-24 sm:px-6 lg:px-8 xl:px-10 animate-fade-in-up'
const ACTIVE = ['RUNNING', 'WAITING', 'PAUSED_WAITING_INSTRUCTION'] as const

const plural = (n: number, one: string, many = `${one}s`) => `${n} ${n === 1 ? one : many}`
/** The hero's line: what needs the person, and only says the rest is moving when something is. */
export const needsLine = (n: number, moving = true) => {
  const first = n === 0 ? 'Nothing needs you.' : `${plural(n, 'thing')} ${n === 1 ? 'needs' : 'need'} you.`
  return moving ? `${first} The rest is moving.` : n === 0 ? `${first} Nothing is moving yet.` : first
}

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
  const team: AgentDto[] = (agents.data ?? []).filter(a => (a.status ?? 'active') !== 'archived')
  const stats = week.data?.stats
  const appList = apps.data?.apps ?? []
  const broken = appList.filter(a => a.chosen === null)
  return {
    live, week, recent, waiting, team, broken, appList,
    running: live.data?.total ?? live.data?.items.length ?? 0,
    finished: stats?.byStatus?.DONE ?? 0,
    failed: stats?.byStatus?.FAILED ?? 0,
  }
}

/** Finished routines this week and whether the apps they use still work: the two numbers both Homes share. */
function SharedTiles({ finished, failed, appList, broken, runsTo = '/runs' }: Pick<ReturnType<typeof useHomeData>, 'finished' | 'failed' | 'appList' | 'broken'> & { runsTo?: string }) {
  return (
    <>
      <NumberTile to={runsTo} value={finished} label="Done by agents this week" tone={finished ? 'ok' : 'neutral'}
        sub={failed ? `${plural(failed, 'run')} failed` : finished ? 'None failed' : 'Nothing has run yet this week'} />
      <NumberTile to="/settings/apps" label="Apps working" tone={broken.length ? 'warn' : 'neutral'}
        value={appList.length ? `${appList.length - broken.length} of ${appList.length}` : '0'}
        sub={broken.length ? `${broken.map(a => a.name).slice(0, 2).join(', ')} not working` : appList.length ? 'All working' : 'Connect your first app'} />
    </>
  )
}

function PersonalHome() {
  const data = useHomeData()
  const { live, week, recent, waiting, team, running } = data
  const areas = useAreaSwitches(true)
  const ready = team.filter(a => a.enabled).length
  const suggestions = [
    'What needs me today?',
    ...(areas.money ? ['How is my portfolio doing?'] : []),
    ...(areas.health ? ['Log my blood pressure'] : []),
    ...(areas.work ? ['What are my deadlines this week?'] : []),
    'Plan my week',
  ].slice(0, 4)

  return (
    <div className={SHELL}>
      <div className="grid grid-cols-1 gap-[18px] xl:grid-cols-[minmax(0,1.6fr)_minmax(340px,1fr)]">
        <HomeHero title={`${greeting()}.`} headline={needsLine(waiting.items.length, running > 0)} suggestions={suggestions} live={running > 0}
          status={[ready ? `${plural(ready, 'agent')} ready` : 'No agents yet', running ? `${plural(running, 'routine')} running now` : null].filter(Boolean).join(' · ')} />
        <HomeCard title="Needs you" count={waiting.items.length} action={more('/tasks/waiting', 'See all')}>
          <NeedsYou items={waiting.items} loading={waiting.loading} limit={2} />
        </HomeCard>
      </div>

      <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        <NumberTile to="/tasks/waiting" value={waiting.items.length} label="Waiting for you" tone={waiting.items.length ? 'warn' : 'ok'}
          sub={waiting.items.length ? 'Approvals and questions' : 'You are all caught up'} />
        <NumberTile to="/runs" value={running} label="Running now" sub={running ? 'Routines going right now' : 'Nothing running'} />
        <SharedTiles {...data} />
      </div>

      <div className="grid grid-cols-1 gap-[18px] xl:grid-cols-[minmax(0,1.6fr)_minmax(340px,1fr)]">
        <div className="grid min-w-0 grid-cols-1 gap-[18px] lg:grid-cols-2">
          <HomeCard title="Work in progress" action={more('/runs', 'All runs')}>
            <LiveRuns items={live.data?.items ?? []} />
            {(recent.data?.items.length ?? 0) > 0 && (
              <>
                <h3 className="mt-2 text-[11.5px] font-bold uppercase tracking-[0.06em] text-gray-500">Recently finished</h3>
                <RecentRuns items={recent.data!.items} />
              </>
            )}
          </HomeCard>
          <HomeCard title="Routine runs, last 7 days" action={more('/runs', 'History')}>
            <WeekChart page={week.data} />
          </HomeCard>
        </div>
        <AgentsCard team={team} />
      </div>

      <Places areas={areas} />
    </div>
  )
}

function AgentsCard({ team }: { team: AgentDto[] }) {
  return (
    <HomeCard title="Your agents" action={more('/agents', 'Manage')}>
      <TeamRows agents={team} limit={5} />
      <Link to="/add-work" className="mt-auto flex items-center justify-center gap-1.5 rounded-xl border-[1.5px] border-dashed border-gray-300 px-3 py-2.5 text-[13.5px] font-semibold text-brand-700 hover:border-brand-400 dark:border-gray-700 dark:text-brand-300">
        <Plus className="h-4 w-4" aria-hidden />Teach an agent a new kind of work
      </Link>
    </HomeCard>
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
    <section aria-label="Your places">
      <h2 className="mb-3 text-[1.15rem] font-bold tracking-tight text-gray-900 dark:text-gray-50">Your places</h2>
      <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3 2xl:grid-cols-4">{tiles}</div>
    </section>
  )
}

/** One blueprint as a line of steps, each with how many jobs are there now; late ones in red. */
function FlowLine({ line }: { line: PanelLine }) {
  const steps = routeOf(line)
  return (
    <li className="flex flex-col gap-2 border-t border-gray-100 py-2.5 first:border-t-0 dark:border-gray-800 md:flex-row md:items-center md:gap-4">
      <span className="w-48 shrink-0 truncate text-sm font-semibold text-gray-900 dark:text-gray-100">{line.name}</span>
      <span className="flex flex-wrap items-center gap-1 text-[12.5px]">
        {steps.map((s, i) => (
          <span key={s.id} className="flex items-center gap-1">
            {i > 0 && <span aria-hidden className="text-gray-400">→</span>}
            <span className={`whitespace-nowrap rounded-full px-2.5 py-1 font-semibold ${s.late > 0
              ? 'bg-bad-soft text-bad' : s.jobs > 0 ? 'bg-brand-50 text-brand-700 dark:bg-brand-500/15 dark:text-brand-300' : 'bg-gray-100 text-gray-500 dark:bg-gray-800 dark:text-gray-400'}`}>
              {s.label}{s.jobs > 0 ? ` · ${s.jobs}` : ''}{s.late > 0 ? ' late' : ''}
            </span>
          </span>
        ))}
      </span>
    </li>
  )
}

/** One first step for a new organization, in the Needs you card. */
function FirstStep({ to, title, text, action }: { to: string; title: string; text: string; action: string }) {
  return (
    <div className="flex flex-col gap-1 rounded-[14px] border border-amber-200 bg-amber-50/60 px-3.5 py-3 dark:border-amber-900/50 dark:bg-amber-500/10">
      <span className="font-semibold text-gray-900 dark:text-gray-100">{title}</span>
      <span className="text-[13px] text-gray-600 dark:text-gray-300">{text}</span>
      <span className="mt-1.5">
        <Link to={to} className="inline-flex items-center gap-1.5 rounded-lg bg-brand-600 px-3 py-1.5 text-[13px] font-semibold text-white hover:bg-brand-700">{action}</Link>
      </span>
    </div>
  )
}

const ORG_LINKS = [
  { to: '/people/chart', label: 'People' },
  { to: '/blueprints', label: 'Blueprints' },
  { to: '/members', label: 'Members' },
  { to: '/organization/guardrails', label: 'Limits' },
  { to: '/organization/agent-templates', label: 'Shared agents' },
  { to: '/pages', label: 'Pages' },
]

function OrganizationHome({ name }: { name: string }) {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const data = useHomeData()
  const { waiting, team, running } = data
  const jobs = useQuery({ queryKey: ['home', 'org-jobs'], queryFn: () => organizationApi.jobs({ status: 'open', limit: 50 }), retry: false })
  const blueprints = useBlueprintsEnabled()
  const panel = useQuery({ queryKey: orgKeys.panel(ws), queryFn: organizationApi.panel, enabled: blueprints.on, retry: false, refetchInterval: 60_000 })
  const open = jobs.data?.items ?? []
  const moving = panel.data?.openJobs ?? open.length
  const now = Date.now()
  // Late: past the time its step allows (panel) or past the day it was wanted by (list).
  const late = new Map<string, string>()
  for (const j of (panel.data?.lines ?? []).flatMap(l => l.jobs)) if (j.clock === 'past_due' || (!!j.dueAt && Date.parse(j.dueAt) < now)) late.set(j.jobId, j.title)
  for (const j of open) if (j.wantedBy && Date.parse(j.wantedBy) < now) late.set(j.id, j.title)
  const lateJobs = [...late.values()]
  const urgent = open.filter(j => j.priority === 'urgent')
  // A stage nobody holds ("queue" or "—") is where work stalls.
  const stalled = open.filter(j => j.stations.some(s => /·\s*(queue|—)$/.test(s)))
  const comingUp = open.filter(j => j.wantedBy && Date.parse(j.wantedBy) >= now).sort((a, b) => a.wantedBy!.localeCompare(b.wantedBy!)).slice(0, 4)
  const lines = (panel.data?.lines ?? []).filter(l => l.jobs.length > 0)
  const ready = team.filter(a => a.enabled).length
  const access = useOrgAccess(blueprints.on)
  // Blueprints not on yet, or the person holds no role: say the first step instead of an empty list.
  const noRole = blueprints.on && access.data != null && access.data.seats.length === 0

  return (
    <div className={SHELL}>
      <div className="grid grid-cols-1 gap-[18px] xl:grid-cols-[minmax(0,1.6fr)_minmax(340px,1fr)]">
        <HomeHero title={`${greeting()}.`} headline={needsLine(waiting.items.length, moving > 0 || running > 0)} live={moving > 0 || running > 0}
          status={`${ready ? `${plural(ready, 'agent')} ready · ` : ''}${jobs.isError && !panel.data ? '' : `${plural(moving, 'job')} moving at `}${name}`}
          suggestions={['What is late this week?', 'Who is away tomorrow?', 'Summarise this week for the team', 'Who is free to pick up work?']} />
        <HomeCard title="Needs you" count={waiting.items.length} action={more('/notifications', 'Inbox')}>
          <NeedsYou items={waiting.items} loading={waiting.loading} limit={2} />
          {blueprints.state === 'notOn' && <FirstStep to="/blueprints" title="Turn on Blueprints"
            text="Blueprints adds your org chart, roles and the jobs that move between teams." action="Turn it on" />}
          {noRole && <FirstStep to="/people/chart" title="You don't have a role yet"
            text="Jobs only come to people with a role. Pick your role on the org chart and press Assign." action="Open the org chart" />}
          {comingUp.length > 0 && (
            <>
              <h3 className="mt-1 text-[11.5px] font-bold uppercase tracking-[0.06em] text-gray-500 dark:text-gray-400">Coming up</h3>
              <ul className="flex flex-col gap-1.5 text-[13.5px] text-gray-700 dark:text-gray-300">
                {comingUp.map(j => (
                  <li key={j.id}><Link to={`/work/jobs/${j.id}`} className="hover:underline">
                    <b className="text-gray-900 dark:text-gray-100">{new Date(j.wantedBy!).toLocaleDateString(undefined, { day: 'numeric', month: 'short' })}</b> · {j.title}
                  </Link></li>
                ))}
              </ul>
            </>
          )}
        </HomeCard>
      </div>

      <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        <NumberTile to="/work/jobs" value={jobs.isError && !panel.data ? '–' : moving} label="Jobs moving"
          sub={urgent.length ? `${urgent.length} urgent` : stalled.length ? `${stalled.length} waiting for someone to pick up`
            : moving > 0 ? 'Every step has someone' : blueprints.on ? 'Start one from Blueprints' : 'Turn on Blueprints to start jobs'} />
        <NumberTile to="/work/panel" value={lateJobs.length} label="Late" tone={lateJobs.length ? 'bad' : 'ok'}
          sub={lateJobs.length ? lateJobs.slice(0, 2).join(', ') : 'Nothing is late'} />
        {/* Run history lives in the Individual account; here the tile opens the person's agents. */}
        <SharedTiles {...data} runsTo="/agents" />
      </div>

      <div className="grid grid-cols-1 gap-[18px] xl:grid-cols-[minmax(0,1.6fr)_minmax(340px,1fr)]">
        <HomeCard title="Where work is right now" action={more('/work/panel', 'All jobs')}>
          {!blueprints.on ? <p className="text-sm text-gray-500 dark:text-gray-400">Jobs show here once Blueprints is on. <Link to="/blueprints" className="font-semibold text-brand-700 hover:underline dark:text-brand-300">Turn on Blueprints</Link>.</p>
            : panel.isError ? <p className="text-sm text-gray-500 dark:text-gray-400">Couldn’t load where work is right now.</p>
            : lines.length === 0 ? <p className="text-sm text-gray-500 dark:text-gray-400">No job is moving right now. Start one from <Link to="/blueprints" className="font-semibold text-brand-700 hover:underline dark:text-brand-300">Blueprints</Link>.</p>
              : <ul>{lines.map(l => <FlowLine key={l.blueprintId} line={l} />)}</ul>}
          <nav aria-label="Run the organization" className="mt-auto flex flex-wrap gap-1.5 border-t border-gray-100 pt-3 dark:border-gray-800">
            {ORG_LINKS.map(l => (
              <Link key={l.to} to={l.to} className="rounded-lg border border-gray-200 px-3 py-1.5 text-[13px] font-semibold text-gray-700 hover:border-brand-300 hover:text-brand-700 dark:border-gray-700 dark:text-gray-300">{l.label}</Link>
            ))}
          </nav>
        </HomeCard>
        <AgentsCard team={team} />
      </div>
    </div>
  )
}
