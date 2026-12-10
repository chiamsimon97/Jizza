import { useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowRight, Building2, Check, Database, FileStack, Plug, Plus, Sparkles, Wand2, X } from 'lucide-react'
import { modulesApi, type ModuleView } from '@/api/modules'
import { Button } from '@/components/ui/Button'
import { EmptyState } from '@/components/ui/EmptyState'
import { Tabs } from '@/components/ui/Tabs'
import { moduleKeys, pageLink, useModulesEnabled } from '../hooks'
import { NewPageDialog } from './NewPageDialog'
import { RecordTypesPanel } from './RecordTypesPanel'
import { ToolsPanel } from './ToolsPanel'
import { agentAreaLink } from './ModulePage'

type Tab = 'pages' | 'tools' | 'lists' | 'approvals'

/** Every page the person built or was given, by agent; the lists Jizza keeps; and, for admins, pages waiting for a yes. */
export function PagesHome() {
  const on = useModulesEnabled()
  const [params, setParams] = useSearchParams()
  const tab = (params.get('tab') as Tab) ?? 'pages'
  const [adding, setAdding] = useState<null | { start: 'describe' | 'layout'; prompt?: string; tools?: { serverId: string; tool: string }[] }>(null)
  const [idea, setIdea] = useState('')
  const list = useQuery({ queryKey: moduleKeys.list(), queryFn: () => modulesApi.list(), enabled: on })
  const reviews = useQuery({ queryKey: moduleKeys.reviews, queryFn: modulesApi.reviews, enabled: on })
  if (!on) return <div className="page"><EmptyState icon={FileStack} title="Pages aren't turned on here" description="This Jizza server hasn't switched on pages yet." /></div>

  const byAgent = new Map<string, ModuleView[]>()
  for (const m of list.data?.mine ?? []) byAgent.set(m.agentName, [...(byAgent.get(m.agentName) ?? []), m])
  const waiting = reviews.data?.length ?? 0

  return (
    <div className="page max-w-6xl">
      <div className="mb-4 flex flex-wrap items-center gap-3">
        <div className="flex-1">
          <h1 className="text-xl font-semibold tracking-tight text-gray-900 dark:text-gray-100">Pages</h1>
          <p className="text-sm text-gray-500">Your own pages inside your agents' areas: lists, boards, numbers and forms on your tools' data.</p>
        </div>
        <Button variant="secondary" onClick={() => setAdding({ start: 'layout' })}><Plus className="h-4 w-4" />Start from a layout</Button>
      </div>
      <Tabs label="Pages" value={tab} onChange={t => setParams(t === 'pages' ? {} : { tab: t })} className="mb-5"
        items={[
          { value: 'pages', label: 'Pages', icon: FileStack },
          { value: 'tools', label: 'Your tools', icon: Plug },
          { value: 'lists', label: 'Lists Jizza keeps', icon: Database },
          ...(waiting ? [{ value: 'approvals' as Tab, label: 'Waiting for you', icon: Building2, count: waiting }] : []),
        ]} />

      {tab === 'tools' && <ToolsPanel onDescribe={(tools, prompt) => setAdding({ start: 'describe', tools, prompt })} />}
      {tab === 'lists' && <RecordTypesPanel />}
      {tab === 'approvals' && <Approvals />}
      {tab === 'pages' && (
        <form onSubmit={e => { e.preventDefault(); setAdding({ start: 'describe', prompt: idea }) }}
          className="group mb-6 flex items-center gap-3 rounded-2xl border border-brand-200 bg-gradient-to-r from-brand-50 via-white to-violet-50 p-2 pl-4 shadow-sm transition focus-within:shadow-glow dark:border-brand-900 dark:from-brand-950/40 dark:via-gray-900 dark:to-violet-950/30">
          <Wand2 className="h-5 w-5 shrink-0 text-brand-500 transition group-focus-within:rotate-12" />
          <input value={idea} onChange={e => setIdea(e.target.value)} aria-label="Describe a page"
            placeholder="Describe a page and Jizza builds it from your tools, such as: my Zerodha holdings with a Sell button"
            className="min-w-0 flex-1 border-0 bg-transparent py-2 text-sm outline-none placeholder:text-gray-400 focus:ring-0" />
          <Button type="submit"><Sparkles className="h-4 w-4" />Build it<ArrowRight className="h-4 w-4" /></Button>
        </form>
      )}
      {tab === 'pages' && (
        list.isLoading ? <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">{[0, 1, 2].map(i => <div key={i} className="h-32 animate-pulse rounded-xl bg-gray-100 dark:bg-gray-800" />)}</div>
          : !(list.data?.mine.length || list.data?.shared.length) ? (
            <EmptyState icon={Sparkles} title="No pages yet"
              description="Make a page for any agent: your Zerodha holdings with a Sell button, a reading list, leads by stage. Or ask Jizza in chat to make one."
              action={{ label: 'Describe a page', onClick: () => setAdding({ start: 'describe' }) }} />
          ) : (
            <div className="space-y-8">
              {[...byAgent.entries()].map(([agent, mods]) => (
                <section key={agent}>
                  <h2 className="mb-2 flex items-center gap-2 text-sm font-semibold text-gray-700 dark:text-gray-300">
                    <Link to={agentAreaLink(mods[0])} className="hover:underline">{agent}</Link>
                    <span className="text-xs font-normal text-gray-400">{mods.reduce((n, m) => n + m.pages.length, 0)} pages</span>
                  </h2>
                  <ModuleGrid mods={mods} />
                </section>
              ))}
              {!!list.data?.shared.length && (
                <section>
                  <h2 className="mb-2 flex items-center gap-2 text-sm font-semibold text-gray-700 dark:text-gray-300"><Building2 className="h-4 w-4" />Shared with you</h2>
                  <ModuleGrid mods={list.data.shared} />
                </section>
              )}
            </div>
          )
      )}
      {adding && <NewPageDialog open onClose={() => setAdding(null)} start={adding.start} initialPrompt={adding.prompt} initialTools={adding.tools} />}
    </div>
  )
}

function ModuleGrid({ mods }: { mods: ModuleView[] }) {
  return (
    <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3">
      {mods.flatMap(m => m.pages.map(p => (
        <Link key={`${m.id}/${p.slug}`} to={pageLink(m.id, p.slug)}
          className="group rounded-xl border border-gray-200 bg-white p-4 shadow-sm transition hover:-translate-y-0.5 hover:border-brand-300 hover:shadow-md dark:border-gray-800 dark:bg-gray-900">
          <div className="mb-3 grid h-16 grid-cols-6 gap-1 rounded-lg bg-gradient-to-br from-brand-50 to-sky-50 p-2 dark:from-brand-950/40 dark:to-sky-950/30">
            {[3, 3, 6, 2, 4].map((w, i) => <span key={i} className="rounded bg-white/80 transition group-hover:bg-white dark:bg-gray-800/80" style={{ gridColumn: `span ${w}` }} />)}
          </div>
          <p className="flex items-center gap-1.5 font-medium text-gray-900 dark:text-gray-100">
            {m.builtBy === 'jizza' && <Sparkles className="h-3.5 w-3.5 text-brand-500" />}{p.title}
          </p>
          <p className="mt-0.5 flex flex-wrap items-center gap-1.5 text-xs text-gray-500">
            {m.pages.length > 1 && <span>{m.name}</span>}
            {!m.mine && m.ownerName && <span>by {m.ownerName}</span>}
            {p.published ? <span>v{p.publishedVersion}</span> : <span className="rounded bg-amber-100 px-1 font-medium text-amber-800 dark:bg-amber-900/40 dark:text-amber-200">draft</span>}
            {m.mine && m.orgStatus === 'approved' && <span className="rounded bg-emerald-100 px-1 text-emerald-800 dark:bg-emerald-900/40 dark:text-emerald-200">shared</span>}
            {m.mine && m.orgStatus === 'pending' && <span className="rounded bg-sky-100 px-1 text-sky-800 dark:bg-sky-900/40 dark:text-sky-200">waiting for approval</span>}
          </p>
        </Link>
      )))}
    </div>
  )
}

/** For an organization's Owner and Admins: pages members asked to share with everyone. */
function Approvals() {
  const qc = useQueryClient()
  const reviews = useQuery({ queryKey: moduleKeys.reviews, queryFn: modulesApi.reviews })
  const [notes, setNotes] = useState<Record<string, string>>({})
  const decide = useMutation({
    mutationFn: ({ id, approve }: { id: string; approve: boolean }) => modulesApi.review(id, approve, notes[id]),
    onSuccess: () => { void qc.invalidateQueries({ queryKey: moduleKeys.all }) },
  })
  if (!reviews.data?.length) return <EmptyState icon={Check} title="Nothing waiting" description="When a member asks to share a page with your organization, it shows here." />
  return (
    <ul className="space-y-3">
      {reviews.data.map(r => (
        <li key={r.module.id} className="rounded-xl border border-gray-200 bg-white p-4 dark:border-gray-800 dark:bg-gray-900">
          <div className="flex flex-wrap items-start gap-3">
            <div className="min-w-0 flex-1">
              <p className="font-medium">{r.module.name} <span className="text-sm font-normal text-gray-500">· {r.module.pages.length} page{r.module.pages.length === 1 ? '' : 's'} · {r.module.agentName}</span></p>
              <p className="text-sm text-gray-500">{r.requestedBy} asked to share it with {r.module.orgName}{r.note ? `: "${r.note}"` : ''}</p>
              <div className="mt-2 flex flex-wrap gap-1.5">
                {r.module.pages.map(p => <Link key={p.slug} to={pageLink(r.module.id, p.slug)} className="rounded-full bg-gray-100 px-2 py-0.5 text-xs hover:bg-gray-200 dark:bg-gray-800">{p.title}</Link>)}
              </div>
            </div>
            <div className="flex flex-col items-end gap-2">
              <input value={notes[r.module.id] ?? ''} onChange={e => setNotes(n => ({ ...n, [r.module.id]: e.target.value }))} placeholder="Note (optional)"
                className="w-56 rounded-lg border-gray-300 text-sm dark:border-gray-700 dark:bg-gray-900 border bg-white px-2.5 outline-none focus:border-brand-500 focus:ring-2 focus:ring-brand-500/20 py-2" />
              <div className="flex gap-2">
                <Button size="sm" variant="secondary" onClick={() => decide.mutate({ id: r.module.id, approve: false })}><X className="h-4 w-4" />Say no</Button>
                <Button size="sm" onClick={() => decide.mutate({ id: r.module.id, approve: true })}><Check className="h-4 w-4" />Approve</Button>
              </div>
            </div>
          </div>
        </li>
      ))}
    </ul>
  )
}
