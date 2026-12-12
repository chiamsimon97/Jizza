import { Link } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { BriefcaseBusiness, HeartPulse, Wallet } from 'lucide-react'
import { agentsApi } from '@/api/agents'
import { HealthTab } from '@/vita/HealthTab'
import { HEALTH_AGENT_KEY, useHealthEnabled } from '@/vita/useHealthEnabled'
import { PortfolioTab } from '@/portfolio/PortfolioTab'
import { FINANCE_AGENT_KEY, usePortfolioEnabled } from '@/portfolio/usePortfolioEnabled'
import { SkeletonRows } from '@/portfolio/components/SkeletonRows'
import { WorkTab } from '@/cato/WorkTab'
import { PROFESSIONAL_AGENT_KEY, useWorkEnabled } from '@/cato/useWorkEnabled'
import { EmptyState } from '@/components/ui/EmptyState'
import type { AgentDto } from '@/types'
import { AgentPagesStrip } from '@/modules/pages/AgentPagesStrip'

/**
 * Health and Money as their own pages in the menu (web redesign phase 4). They show exactly what Vita's
 * Health tab and Kai's Portfolio tab showed, for the same agent and with the same address parameters
 * (?person=, ?view=, …); only the place changes. The old agent-page addresses redirect here.
 */
function useAreaAgent(key: string) {
  const query = useQuery({ queryKey: ['agents'], queryFn: () => agentsApi.list() })
  return { ...query, agent: query.data?.find(a => a.key === key) }
}

function AreaHeader({ icon: Icon, title, agent, about, tone }: { icon: typeof Wallet; title: string; agent: AgentDto; about: string; tone: string }) {
  return (
    <div className="mb-5 flex flex-wrap items-center gap-3">
      <span className={`grid h-10 w-10 shrink-0 place-items-center rounded-panel ${tone}`}><Icon className="h-5 w-5" /></span>
      <div className="min-w-0 flex-1">
        <h1 className="flex flex-wrap items-center gap-2 text-xl font-semibold tracking-tight text-gray-900 dark:text-gray-100">
          {title}
          <span className="rounded-full bg-gray-100 px-2 py-0.5 text-xs font-medium text-gray-600 dark:bg-gray-800 dark:text-gray-300">
            Looked after by <Link to={`/agents/${agent.id}`} className="hover:underline">{agent.name}</Link>
          </span>
        </h1>
        <p className="text-sm text-gray-500 dark:text-gray-400">{about}</p>
      </div>
    </div>
  )
}

function Unavailable({ what, agentName }: { what: string; agentName: string }) {
  return (
    <div className="page">
      <EmptyState icon={what === 'Health' ? HeartPulse : what === 'Work' ? BriefcaseBusiness : Wallet} title={`${what} isn't turned on here`}
        description={`This Jizza server hasn't switched on ${agentName}'s ${what.toLowerCase()} pages. Ask whoever runs it, or check back later.`} />
    </div>
  )
}

export function HealthPage() {
  const { agent, isLoading } = useAreaAgent(HEALTH_AGENT_KEY)
  const enabled = useHealthEnabled(agent)
  if (isLoading) return <div className="page"><SkeletonRows rows={4} /></div>
  if (!agent || !enabled) return <Unavailable what="Health" agentName={agent?.name ?? 'Vita'} />
  return (
    <div className="page max-w-7xl">
      <AreaHeader icon={HeartPulse} title="Health" agent={agent} tone="bg-[rgb(var(--agent-health)/0.12)] text-[rgb(var(--agent-health))]"
        about="Health records for you and the people you look after. Only you, and the people you share with, can see them." />
      <AgentPagesStrip agentId={agent.id} agentName={agent.name} />
      <HealthTab agent={agent} />
    </div>
  )
}

export function MoneyPage() {
  const { agent, isLoading } = useAreaAgent(FINANCE_AGENT_KEY)
  const enabled = usePortfolioEnabled(agent)
  if (isLoading) return <div className="page"><SkeletonRows rows={4} /></div>
  if (!agent || !enabled) return <Unavailable what="Money" agentName={agent?.name ?? 'Kai'} />
  return (
    <div className="page max-w-7xl">
      <AreaHeader icon={Wallet} title="Money" agent={agent} tone="bg-[rgb(var(--agent-finance)/0.12)] text-[rgb(var(--agent-finance))]"
        about="Your money in one place: what you earn, owe, hold and need. Kai tracks and flags things; it never buys, sells or moves money." />
      <AgentPagesStrip agentId={agent.id} agentName={agent.name} />
      <PortfolioTab agent={agent} />
    </div>
  )
}

export function WorkPage() {
  const { agent, isLoading } = useAreaAgent(PROFESSIONAL_AGENT_KEY)
  const enabled = useWorkEnabled(agent)
  if (isLoading) return <div className="page"><SkeletonRows rows={4} /></div>
  if (!agent || !enabled) return <Unavailable what="Work" agentName={agent?.name ?? 'Cato'} />
  return (
    <div className="page max-w-7xl">
      <AreaHeader icon={BriefcaseBusiness} title="Work" agent={agent} tone="bg-[rgb(var(--agent-professional)/0.12)] text-[rgb(var(--agent-professional))]"
        about="Your career in one place: jobs, skills and certificates. Tell Cato in chat and it lands here, with Undo." />
      <AgentPagesStrip agentId={agent.id} agentName={agent.name} />
      <WorkTab agent={agent} />
    </div>
  )
}

/** Whether Health, Money and Work belong in the menu: the same server switches the pages use, asked once. */
export function useAreaSwitches(ask: boolean) {
  const health = useHealthEnabled(ask ? { key: HEALTH_AGENT_KEY } : undefined)
  const money = usePortfolioEnabled(ask ? { key: FINANCE_AGENT_KEY } : undefined)
  const work = useWorkEnabled(ask ? { key: PROFESSIONAL_AGENT_KEY } : undefined)
  return { health, money, work }
}
