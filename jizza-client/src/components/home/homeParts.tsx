import { useState, type ReactNode } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { ArrowRight, ArrowUp, CheckCircle2, Sparkles, XCircle, type LucideIcon } from 'lucide-react'
import { useAssistantStore } from '@/jizza/assistantStore'
import { AgentAvatar } from '@/components/agents/agentParts'
import { WAIT_ICON, ago } from '@/components/home/WaitingForMe'
import { WAIT_LABEL, type WaitItem } from '@/components/home/waiting'
import type { AgentDto, RunHistoryPage, RunSummary } from '@/types'

/* The pieces both Homes are made of: the hero with the ask box, number tiles, panels, the week chart. */

export function greeting(now = new Date()): string {
  const h = now.getHours()
  return h < 5 ? 'Working late' : h < 12 ? 'Good morning' : h < 17 ? 'Good afternoon' : 'Good evening'
}

const today = (now = new Date()) =>
  new Intl.DateTimeFormat(undefined, { weekday: 'long', day: 'numeric', month: 'long' }).format(now)

/**
 * The top of Home: date, greeting, one line on what is going on, and a box that sends straight to
 * Jizza. Suggestions fill the box; pressing Ask starts a new chat with the words already sent.
 */
export function HomeHero({ title, summary, suggestions, agents, badge }: {
  title: string
  summary: ReactNode
  suggestions: string[]
  agents: AgentDto[]
  badge?: string
}) {
  const navigate = useNavigate()
  const [text, setText] = useState('')
  const ask = (words: string) => {
    const q = words.trim()
    if (!q) return
    const store = useAssistantStore.getState()
    store.newConversation()
    void store.send(q)
    navigate('/chat')
  }
  const shown = agents.filter(a => (a.status ?? 'active') !== 'archived').slice(0, 5)
  return (
    <section className="relative overflow-hidden rounded-3xl bg-gradient-to-br from-brand-700 via-brand-600 to-violet-600 px-6 py-7 text-white shadow-lg sm:px-10 sm:py-9">
      <div aria-hidden className="pointer-events-none absolute -right-24 -top-24 h-80 w-80 rounded-full bg-white/10 blur-3xl" />
      <div aria-hidden className="pointer-events-none absolute -bottom-32 left-1/3 h-72 w-72 rounded-full bg-fuchsia-400/20 blur-3xl" />
      <div className="relative grid gap-8 lg:grid-cols-[minmax(0,1fr)_auto] lg:items-end">
        <div className="min-w-0">
          <p className="flex flex-wrap items-center gap-2 text-sm font-medium text-white/75">
            <span>{today()}</span>
            {badge && <span className="rounded-full bg-white/15 px-2.5 py-0.5 text-xs text-white">{badge}</span>}
          </p>
          <h1 className="mt-1 text-3xl font-semibold tracking-tight sm:text-4xl">{title}</h1>
          <p className="mt-2 max-w-2xl text-base text-white/85">{summary}</p>
          <form onSubmit={e => { e.preventDefault(); ask(text) }}
            className="mt-6 flex max-w-3xl items-center gap-2 rounded-2xl bg-white p-2 pl-4 shadow-xl ring-1 ring-black/5 focus-within:ring-4 focus-within:ring-white/30 dark:bg-gray-900">
            <Sparkles className="h-5 w-5 shrink-0 text-brand-600 dark:text-brand-400" aria-hidden />
            <input value={text} onChange={e => setText(e.target.value)} aria-label="Ask Jizza"
              placeholder="Ask Jizza anything, or tell it what to do..."
              className="min-w-0 flex-1 border-0 bg-transparent py-2 text-base text-gray-900 placeholder:text-gray-400 focus:outline-none focus:ring-0 dark:text-gray-100" />
            <button type="submit" disabled={!text.trim()}
              className="inline-flex shrink-0 items-center gap-1.5 rounded-xl bg-brand-600 px-4 py-2.5 text-sm font-semibold text-white transition hover:bg-brand-700 disabled:opacity-40">
              Ask <ArrowUp className="h-4 w-4" aria-hidden />
            </button>
          </form>
          {suggestions.length > 0 && (
            <div className="mt-3 flex flex-wrap gap-2">
              {suggestions.map(s => (
                <button key={s} type="button" onClick={() => setText(s)}
                  className="rounded-full border border-white/25 bg-white/10 px-3 py-1.5 text-sm text-white backdrop-blur transition hover:bg-white/20">
                  {s}
                </button>
              ))}
              <Link to="/chat" className="inline-flex items-center gap-1 rounded-full px-3 py-1.5 text-sm text-white/85 hover:text-white hover:underline">
                Open chat <ArrowRight className="h-3.5 w-3.5" aria-hidden />
              </Link>
            </div>
          )}
        </div>
        {shown.length > 0 && (
          <Link to="/agents" className="group hidden flex-col items-end gap-2 lg:flex" aria-label="Your agents">
            <div className="flex -space-x-3">
              {shown.map(a => (
                <span key={a.id} className="rounded-full bg-white p-0.5 shadow-md transition group-hover:-translate-y-0.5" title={a.name}>
                  <AgentAvatar agent={a} size={48} />
                </span>
              ))}
            </div>
            <span className="text-sm text-white/80 group-hover:text-white">
              {shown.length === 1 ? `${shown[0].name} is ready` : `${shown.map(a => a.name).slice(0, 3).join(', ')}${shown.length > 3 ? ' and more' : ''} are ready`}
            </span>
          </Link>
        )}
      </div>
    </section>
  )
}

const TONES = {
  brand: 'bg-brand-50 text-brand-700 dark:bg-brand-950/60 dark:text-brand-300',
  amber: 'bg-amber-50 text-amber-700 dark:bg-amber-950/50 dark:text-amber-300',
  emerald: 'bg-emerald-50 text-emerald-700 dark:bg-emerald-950/50 dark:text-emerald-300',
  sky: 'bg-sky-50 text-sky-700 dark:bg-sky-950/50 dark:text-sky-300',
  red: 'bg-red-50 text-red-700 dark:bg-red-950/50 dark:text-red-300',
} as const
export type Tone = keyof typeof TONES

/** One headline number that opens the page behind it. */
export function StatTile({ to, icon: Icon, label, value, caption, tone, live }: {
  to: string; icon: LucideIcon; label: string; value: ReactNode; caption: ReactNode; tone: Tone; live?: boolean
}) {
  return (
    <Link to={to}
      className="group flex items-center gap-4 rounded-2xl border border-gray-200 bg-white p-4 shadow-card transition hover:-translate-y-0.5 hover:border-brand-300 hover:shadow-md dark:border-gray-800 dark:bg-gray-900 dark:hover:border-brand-700">
      <span className={`relative flex h-12 w-12 shrink-0 items-center justify-center rounded-xl ${TONES[tone]}`}>
        <Icon className="h-6 w-6" aria-hidden />
        {live && <span aria-hidden className="absolute -right-0.5 -top-0.5 h-3 w-3 animate-pulse rounded-full bg-emerald-500 ring-2 ring-white dark:ring-gray-900" />}
      </span>
      <span className="min-w-0 flex-1">
        <span className="block text-sm text-gray-500 dark:text-gray-400">{label}</span>
        <span className="block text-2xl font-semibold tabular-nums text-gray-900 dark:text-gray-50">{value}</span>
        <span className="block truncate text-xs text-gray-500 dark:text-gray-400">{caption}</span>
      </span>
      <ArrowRight className="h-4 w-4 shrink-0 text-gray-300 transition group-hover:translate-x-0.5 group-hover:text-brand-500" aria-hidden />
    </Link>
  )
}

/** A titled panel; `fill` lets it stretch to the height of its row. */
export function Panel({ title, icon: Icon, action, children, className = '' }: {
  title: string; icon?: LucideIcon; action?: ReactNode; children: ReactNode; className?: string
}) {
  return (
    <section className={`flex flex-col rounded-2xl border border-gray-200 bg-white p-5 shadow-card dark:border-gray-800 dark:bg-gray-900 ${className}`}>
      <div className="mb-3 flex items-center justify-between gap-2">
        <h2 className="flex items-center gap-2 font-semibold text-gray-900 dark:text-gray-100">
          {Icon && <Icon className="h-4 w-4 text-brand-600 dark:text-brand-400" aria-hidden />}{title}
        </h2>
        {action}
      </div>
      <div className="flex min-h-0 flex-1 flex-col">{children}</div>
    </section>
  )
}

export const more = (to: string, label: string) => (
  <Link to={to} className="inline-flex items-center gap-1 text-sm font-medium text-brand-600 hover:underline dark:text-brand-400">
    {label}<ArrowRight className="h-3.5 w-3.5" aria-hidden />
  </Link>
)

/** What waits on the person, as rows that open the request; an empty list says so in one friendly line. */
export function WaitingRows({ items, loading, limit = 6 }: { items: WaitItem[]; loading: boolean; limit?: number }) {
  if (loading) return <div className="space-y-2">{[0, 1, 2].map(i => <div key={i} className="h-12 animate-pulse rounded-xl bg-gray-100 dark:bg-gray-800" />)}</div>
  if (items.length === 0) {
    return (
      <div className="flex flex-1 items-center gap-4 rounded-xl bg-gradient-to-r from-emerald-50 to-transparent p-4 dark:from-emerald-950/40">
        <span className="flex h-11 w-11 shrink-0 items-center justify-center rounded-full bg-emerald-100 text-emerald-600 dark:bg-emerald-900/60 dark:text-emerald-300">
          <CheckCircle2 className="h-6 w-6" aria-hidden />
        </span>
        <span>
          <span className="block font-medium text-gray-900 dark:text-gray-100">Nothing is waiting for you.</span>
          <span className="block text-sm text-gray-500 dark:text-gray-400">Approvals, questions and reviews from your agents show up here.</span>
        </span>
      </div>
    )
  }
  return (
    <ul className="-mx-2 space-y-1">
      <li className="sr-only" role="status" aria-live="polite">{items.length} waiting for you</li>
      {items.slice(0, limit).map(item => {
        const Icon = WAIT_ICON[item.kind]
        return (
          <li key={item.id}>
            <Link to={item.to} className="flex items-center gap-3 rounded-xl px-2 py-2.5 transition hover:bg-gray-50 dark:hover:bg-gray-800/60">
              <span className={`flex h-9 w-9 shrink-0 items-center justify-center rounded-lg ${item.urgent ? TONES.red : TONES.amber}`}>
                <Icon className="h-4 w-4" aria-hidden />
              </span>
              <span className="min-w-0 flex-1">
                <span className="block truncate text-sm font-medium text-gray-900 dark:text-gray-100">{item.title}</span>
                <span className="block truncate text-xs text-gray-500">
                  {[WAIT_LABEL[item.kind] + (item.urgent ? ' · urgent' : ''), item.who, item.why].filter(Boolean).join(' · ')}
                </span>
              </span>
              <span className="shrink-0 text-xs text-gray-400">{ago(item.at)}</span>
            </Link>
          </li>
        )
      })}
    </ul>
  )
}

const STATUS_WORD: Partial<Record<string, string>> = { RUNNING: 'Running', WAITING: 'Waiting', PAUSED_WAITING_INSTRUCTION: 'Needs you' }

/** Routines going now, each with how long it has been going. */
export function LiveRuns({ items }: { items: RunSummary[] }) {
  if (items.length === 0) return <p className="text-sm text-gray-500 dark:text-gray-400">Nothing is running right now.</p>
  return (
    <ul className="-mx-2 space-y-0.5">
      {items.map(r => (
        <li key={r.id}>
          <Link to={`/runs?run=${r.id}`} className="flex items-center gap-3 rounded-lg px-2 py-2 transition hover:bg-gray-50 dark:hover:bg-gray-800/60">
            <span className="relative flex h-2.5 w-2.5 shrink-0" aria-hidden>
              {r.status === 'RUNNING' && <span className="absolute inline-flex h-full w-full animate-ping rounded-full bg-emerald-400 opacity-75" />}
              <span className={`relative inline-flex h-2.5 w-2.5 rounded-full ${r.status === 'RUNNING' ? 'bg-emerald-500' : 'bg-amber-500'}`} />
            </span>
            <span className="min-w-0 flex-1 truncate text-sm text-gray-900 dark:text-gray-100">{r.workflowName}</span>
            <span className="shrink-0 text-xs text-gray-500">{STATUS_WORD[r.status] ?? 'Going'}{r.startedAt ? ` · ${ago(r.startedAt)}` : ''}</span>
          </Link>
        </li>
      ))}
    </ul>
  )
}

/** Finished routines: a tick or a cross, the name, and when. */
export function RecentRuns({ items }: { items: RunSummary[] }) {
  if (items.length === 0) return null
  return (
    <ul className="-mx-2 space-y-0.5">
      {items.map(r => {
        const failed = r.status === 'FAILED'
        const Icon = failed ? XCircle : CheckCircle2
        return (
          <li key={r.id}>
            <Link to={`/runs?run=${r.id}`} className="flex items-center gap-3 rounded-lg px-2 py-1.5 transition hover:bg-gray-50 dark:hover:bg-gray-800/60">
              <Icon className={`h-4 w-4 shrink-0 ${failed ? 'text-red-500' : 'text-emerald-500'}`} aria-label={failed ? 'Failed' : 'Finished'} />
              <span className="min-w-0 flex-1 truncate text-sm text-gray-700 dark:text-gray-300">{r.workflowName}</span>
              <span className="shrink-0 text-xs text-gray-400">{ago(r.endedAt ?? r.startedAt)}</span>
            </Link>
          </li>
        )
      })}
    </ul>
  )
}

/**
 * Routine runs per day for the last 7 days: finished (brand) with failed stacked on top (status red),
 * a legend, and a hover line per day. Numbers live in the tooltip and the table for screen readers.
 */
export function WeekChart({ page }: { page: RunHistoryPage | undefined }) {
  const [hover, setHover] = useState<number | null>(null)
  const days = lastSevenDays(page)
  const max = Math.max(1, ...days.map(d => d.done + d.failed))
  const fmt = new Intl.DateTimeFormat(undefined, { weekday: 'short' })
  const long = new Intl.DateTimeFormat(undefined, { weekday: 'long', day: 'numeric', month: 'short' })
  const total = days.reduce((n, d) => n + d.done + d.failed, 0)
  return (
    <div className="flex flex-1 flex-col">
      <div className="mb-3 flex items-center gap-4 text-xs text-gray-600 dark:text-gray-400">
        <span className="flex items-center gap-1.5"><span className="h-2.5 w-2.5 rounded-sm bg-brand-500" aria-hidden />Finished</span>
        <span className="flex items-center gap-1.5"><span className="h-2.5 w-2.5 rounded-sm bg-red-500" aria-hidden />Failed</span>
        <span className="ml-auto h-4 text-gray-700 dark:text-gray-300" aria-live="polite">
          {hover !== null ? `${long.format(days[hover].date)}: ${days[hover].done} finished, ${days[hover].failed} failed` : `${total} runs in 7 days`}
        </span>
      </div>
      <div className="relative flex min-h-[9rem] flex-1 items-end gap-3 border-b border-gray-200 dark:border-gray-800" aria-hidden>
        {days.map((d, i) => {
          const h = ((d.done + d.failed) / max) * 100
          return (
            <div key={i} className="flex h-full flex-1 cursor-default flex-col justify-end" onMouseEnter={() => setHover(i)} onMouseLeave={() => setHover(null)}>
              <div className={`mx-auto flex w-full max-w-[3rem] flex-col justify-end gap-[2px] transition-opacity ${hover !== null && hover !== i ? 'opacity-40' : ''}`} style={{ height: `${h}%` }}>
                {d.failed > 0 && <div className="rounded-t bg-red-500" style={{ flexGrow: d.failed }} />}
                {d.done > 0 && <div className={`bg-brand-500 ${d.failed > 0 ? '' : 'rounded-t'}`} style={{ flexGrow: d.done }} />}
              </div>
              {d.done + d.failed === 0 && <div className="mx-auto h-[2px] w-full max-w-[3rem] rounded bg-gray-200 dark:bg-gray-700" />}
            </div>
          )
        })}
      </div>
      <div className="mt-1.5 flex gap-3" aria-hidden>
        {days.map((d, i) => <span key={i} className={`flex-1 text-center text-xs ${i === days.length - 1 ? 'font-semibold text-gray-900 dark:text-gray-100' : 'text-gray-500'}`}>{i === days.length - 1 ? 'Today' : fmt.format(d.date)}</span>)}
      </div>
      <table className="sr-only">
        <caption>Routine runs per day, last 7 days</caption>
        <thead><tr><th>Day</th><th>Finished</th><th>Failed</th></tr></thead>
        <tbody>{days.map((d, i) => <tr key={i}><td>{long.format(d.date)}</td><td>{d.done}</td><td>{d.failed}</td></tr>)}</tbody>
      </table>
    </div>
  )
}

/** The page's day buckets folded onto the last 7 calendar days, so empty days still show. */
export function lastSevenDays(page: RunHistoryPage | undefined, now = new Date()) {
  const start = new Date(now.getFullYear(), now.getMonth(), now.getDate())
  const days = Array.from({ length: 7 }, (_, i) => ({ date: new Date(start.getTime() - (6 - i) * 86_400_000), done: 0, failed: 0 }))
  for (const b of page?.buckets ?? []) {
    const t = new Date(b.start)
    const day = new Date(t.getFullYear(), t.getMonth(), t.getDate()).getTime()
    const slot = days.find(d => d.date.getTime() === day)
    if (slot) { slot.done += b.done; slot.failed += b.failed }
  }
  return days
}

export const weekAgo = (now = new Date()) =>
  new Date(now.getFullYear(), now.getMonth(), now.getDate() - 6).toISOString()

/** Agents as rows with their picture, what they look after, and whether they are on. */
export function TeamRows({ agents, limit = 6 }: { agents: AgentDto[]; limit?: number }) {
  if (agents.length === 0) return <p className="text-sm text-gray-500">No agents yet.</p>
  return (
    <>
      <ul className="-mx-2 space-y-0.5">
        {agents.slice(0, limit).map(a => {
          const on = a.enabled && (a.status ?? 'active') === 'active'
          return (
            <li key={a.id}>
              <Link to={`/agents/${a.id}`} aria-label={a.name} className="flex items-center gap-3 rounded-xl px-2 py-2 transition hover:bg-gray-50 dark:hover:bg-gray-800/60">
                <AgentAvatar agent={a} size={34} />
                <span className="min-w-0 flex-1">
                  <span className="block truncate text-sm font-medium text-gray-900 dark:text-gray-100">{a.name}</span>
                  <span className="block truncate text-xs text-gray-500">
                    {a.orchestrator ? 'Leads your team' : a.description || (a.domain ? `Looks after ${a.domain}` : 'Your agent')}
                  </span>
                </span>
                <span className={`shrink-0 rounded-full px-2 py-0.5 text-xs font-medium ${
                  a.status === 'draft' ? 'bg-gray-100 text-gray-600 dark:bg-gray-800 dark:text-gray-300'
                    : on ? TONES.emerald : TONES.amber}`}>
                  {a.status === 'draft' ? 'Draft' : on ? 'Ready' : 'Paused'}
                </span>
              </Link>
            </li>
          )
        })}
      </ul>
      {agents.length > limit && <Link to="/agents" className="mt-1 text-xs text-gray-500 hover:underline">and {agents.length - limit} more</Link>}
    </>
  )
}

/** A big tappable shortcut: an area (Health, Money, Work) or one of the person's pages. */
export function Shortcut({ to, icon: Icon, title, caption, tone }: { to: string; icon: LucideIcon; title: string; caption: string; tone: Tone }) {
  return (
    <Link to={to} className="group flex items-center gap-3 rounded-2xl border border-gray-200 bg-white p-4 shadow-card transition hover:-translate-y-0.5 hover:border-brand-300 hover:shadow-md dark:border-gray-800 dark:bg-gray-900 dark:hover:border-brand-700">
      <span className={`flex h-10 w-10 shrink-0 items-center justify-center rounded-xl ${TONES[tone]}`}><Icon className="h-5 w-5" aria-hidden /></span>
      <span className="min-w-0 flex-1">
        <span className="block truncate text-sm font-semibold text-gray-900 dark:text-gray-100">{title}</span>
        <span className="block truncate text-xs text-gray-500">{caption}</span>
      </span>
      <ArrowRight className="h-4 w-4 shrink-0 text-gray-300 transition group-hover:translate-x-0.5 group-hover:text-brand-500" aria-hidden />
    </Link>
  )
}
