import { useMemo, useState } from 'react'
import { Link } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { ChevronDown, Database, Eye, Plug, Search, Share2, Wand2, Workflow, Zap } from 'lucide-react'
import { modulesApi, type ToolUse } from '@/api/modules'
import { EmptyState } from '@/components/ui/EmptyState'
import { builderLink, moduleKeys } from '../hooks'
import { toolRole } from './DescribePage'

/**
 * Every connector tool the person has, what it does, and where their pages use it: which part it
 * fills and which buttons send to it. From here a tool starts a new page.
 */
export function ToolsPanel({ onDescribe }: { onDescribe: (tools: { serverId: string; tool: string }[], prompt: string) => void }) {
  const sources = useQuery({ queryKey: moduleKeys.sources, queryFn: modulesApi.sources, staleTime: 60_000 })
  const uses = useQuery({ queryKey: [...moduleKeys.all, 'tool-uses'], queryFn: modulesApi.toolUses })
  const [q, setQ] = useState('')
  const [closed, setClosed] = useState<Set<string>>(new Set())
  const [only, setOnly] = useState<'all' | 'used' | 'reads' | 'changes'>('all')

  const byTool = useMemo(() => {
    const m = new Map<string, ToolUse[]>()
    for (const u of uses.data ?? []) {
      const k = u.kind === 'mcp' ? `mcp:${u.serverId}/${u.tool}` : `${u.kind === 'record' ? 'records' : u.kind}:${u.target}`
      m.set(k, [...(m.get(k) ?? []), u])
    }
    return m
  }, [uses.data])

  if (sources.isLoading) return <div className="space-y-3">{[0, 1].map(i => <div key={i} className="h-28 animate-pulse rounded-xl bg-gray-100 dark:bg-gray-800" />)}</div>
  const servers = sources.data?.mcp ?? []
  const lists = sources.data?.recordTypes ?? []
  const flows = sources.data?.workflows ?? []
  if (!servers.length && !lists.length) {
    return <EmptyState icon={Plug} title="No tools yet" description="Add a connector (Zerodha Kite, Gmail, Notion and more) and its tools show here, ready to put on a page." />
  }
  const match = (label: string, desc?: string | null) => !q || `${label} ${desc ?? ''}`.toLowerCase().includes(q.toLowerCase())

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center gap-2">
        <label className="relative min-w-[14rem] flex-1">
          <Search className="pointer-events-none absolute left-2.5 top-2.5 h-4 w-4 text-gray-400" />
          <input value={q} onChange={e => setQ(e.target.value)} placeholder="Find a tool"
            className="w-full rounded-lg border border-gray-300 bg-white py-2 pl-8 pr-3 text-sm outline-none focus:border-brand-500 focus:ring-2 focus:ring-brand-500/20 dark:border-gray-700 dark:bg-gray-900" />
        </label>
        <div role="group" aria-label="Show" className="flex rounded-lg bg-gray-100 p-0.5 text-xs dark:bg-gray-800">
          {([['all', 'All'], ['used', 'On my pages'], ['reads', 'Shows data'], ['changes', 'Changes things']] as const).map(([v, l]) => (
            <button key={v} type="button" aria-pressed={only === v} onClick={() => setOnly(v)}
              className={`rounded-md px-2.5 py-1 font-medium transition ${only === v ? 'bg-white text-brand-700 shadow-sm dark:bg-gray-900 dark:text-brand-300' : 'text-gray-500'}`}>{l}</button>
          ))}
        </div>
      </div>

      {servers.map(s => {
        const tools = s.tools.filter(t => match(t.label, t.description)).filter(t => {
          const used = byTool.has(`mcp:${s.serverId}/${t.name}`)
          return only === 'all' || (only === 'used' && used) || (only === 'reads' && t.reads) || (only === 'changes' && !t.reads)
        })
        if (!tools.length) return null
        const isClosed = closed.has(s.serverId)
        const usedCount = s.tools.filter(t => byTool.has(`mcp:${s.serverId}/${t.name}`)).length
        return (
          <section key={s.serverId} className="overflow-hidden rounded-xl border border-gray-200 bg-white shadow-sm dark:border-gray-800 dark:bg-gray-900">
            <header className="flex items-center gap-3 border-b border-gray-100 px-4 py-3 dark:border-gray-800">
              <button type="button" onClick={() => setClosed(c => { const n = new Set(c); if (n.has(s.serverId)) n.delete(s.serverId); else n.add(s.serverId); return n })}
                aria-expanded={!isClosed} className="flex min-w-0 flex-1 items-center gap-2 text-left">
                <ChevronDown className={`h-4 w-4 text-gray-400 transition-transform ${isClosed ? '-rotate-90' : ''}`} />
                <span className="grid h-8 w-8 place-items-center rounded-lg bg-gray-100 dark:bg-gray-800"><Plug className="h-4 w-4 text-gray-500" /></span>
                <span>
                  <span className="block font-semibold text-gray-900 dark:text-gray-100">{s.name}</span>
                  <span className="block text-xs text-gray-500">{s.tools.length} tools · {usedCount} on your pages{s.ready ? '' : ' · sign in first'}</span>
                </span>
              </button>
              <button type="button" onClick={() => onDescribe(s.tools.map(t => ({ serverId: s.serverId, tool: t.name })), `A page for my ${s.name}: `)}
                className="inline-flex items-center gap-1.5 rounded-lg border border-brand-200 px-3 py-1.5 text-xs font-medium text-brand-700 transition hover:bg-brand-50 active:scale-95 dark:border-brand-900 dark:text-brand-300">
                <Wand2 className="h-3.5 w-3.5" />Build a page from {s.name}
              </button>
            </header>
            {!isClosed && (
              <ul className="divide-y divide-gray-100 dark:divide-gray-800">
                {tools.map(t => {
                  const role = toolRole(t)
                  const used = byTool.get(`mcp:${s.serverId}/${t.name}`) ?? []
                  return (
                    <li key={t.name} className="group grid grid-cols-1 gap-2 px-4 py-3 transition hover:bg-gray-50/60 md:grid-cols-[minmax(0,1fr)_minmax(0,1.2fr)_auto] dark:hover:bg-gray-800/40">
                      <div className="flex min-w-0 items-start gap-2.5">
                        <span className={`mt-0.5 grid h-7 w-7 shrink-0 place-items-center rounded-lg ${role.reads ? 'bg-brand-50 text-brand-600 dark:bg-brand-900/30' : 'bg-amber-50 text-amber-600 dark:bg-amber-900/30'}`}>
                          {role.reads ? <Eye className="h-3.5 w-3.5" /> : <Zap className="h-3.5 w-3.5" />}
                        </span>
                        <div className="min-w-0">
                          <p className="text-sm font-medium text-gray-900 dark:text-gray-100">{t.label} <span className={`ml-1 rounded-full px-1.5 py-0.5 text-[10px] font-medium ${role.reads ? 'bg-brand-50 text-brand-700 dark:bg-brand-900/30 dark:text-brand-200' : 'bg-amber-50 text-amber-800 dark:bg-amber-900/30 dark:text-amber-200'}`}>{role.label}</span></p>
                          {t.description && <p className="line-clamp-2 text-xs text-gray-500">{t.description}</p>}
                          <p className="mt-0.5 text-[11px] text-gray-400">{role.reads ? 'Can fill a table, cards, numbers or a chart' : 'Can be a button or a form; it always asks you first'}</p>
                        </div>
                      </div>
                      <Uses uses={used} />
                      <div className="flex items-start justify-end">
                        <button type="button" onClick={() => onDescribe([{ serverId: s.serverId, tool: t.name }], role.reads ? `Show my ${t.label.toLowerCase()} ` : `A form that ${t.label.toLowerCase()} `)}
                          className="inline-flex items-center gap-1 rounded-lg px-2 py-1 text-xs font-medium text-brand-600 opacity-70 transition hover:bg-brand-50 group-hover:opacity-100 dark:hover:bg-brand-900/20">
                          <Wand2 className="h-3.5 w-3.5" />Use in a new page
                        </button>
                      </div>
                    </li>
                  )
                })}
              </ul>
            )}
          </section>
        )
      })}

      {(lists.length > 0 || flows.length > 0) && only !== 'changes' && (
        <section className="rounded-xl border border-gray-200 bg-white p-4 shadow-sm dark:border-gray-800 dark:bg-gray-900">
          <p className="mb-2 text-sm font-semibold">Lists Jizza keeps and workflows</p>
          <ul className="space-y-2">
            {lists.filter(l => match(l.name)).map(l => (
              <li key={l.id} className="grid grid-cols-1 gap-2 md:grid-cols-[minmax(0,1fr)_minmax(0,1.2fr)]">
                <span className="flex items-center gap-2 text-sm"><Database className="h-4 w-4 text-gray-400" />{l.name} <span className="text-xs text-gray-400">{l.rows} rows</span></span>
                <Uses uses={byTool.get(`records:${l.id}`) ?? []} />
              </li>
            ))}
            {flows.filter(f => match(f.name)).filter(f => byTool.has(`workflow:${f.id}`)).map(f => (
              <li key={f.id} className="grid grid-cols-1 gap-2 md:grid-cols-[minmax(0,1fr)_minmax(0,1.2fr)]">
                <span className="flex items-center gap-2 text-sm"><Workflow className="h-4 w-4 text-gray-400" />{f.name}</span>
                <Uses uses={byTool.get(`workflow:${f.id}`) ?? []} />
              </li>
            ))}
          </ul>
        </section>
      )}
    </div>
  )
}

/** Where a tool is used: one chip per page and direction, linking to that page's map. */
function Uses({ uses }: { uses: ToolUse[] }) {
  if (!uses.length) return <p className="self-center text-xs text-gray-400">Not on any page yet</p>
  const byPage = new Map<string, ToolUse[]>()
  for (const u of uses) {
    const k = `${u.moduleId}/${u.slug}/${u.role}`
    byPage.set(k, [...(byPage.get(k) ?? []), u])
  }
  return (
    <div className="flex flex-wrap items-start gap-1.5">
      {[...byPage.values()].map(list => {
        const u = list[0]
        const reads = u.role === 'reads'
        const what = reads
          ? list.length === 1 ? u.componentTitle : `${list.length} parts`
          : list.length === 1 ? `${u.actionLabel} on ${u.componentTitle}` : `${list.length} buttons`
        const tip = list.map(x => (reads ? x.componentTitle : `${x.actionLabel} (${x.componentTitle})`)).join(', ')
        return (
          <Link key={`${u.moduleId}/${u.slug}/${u.role}`} to={`${builderLink(u.moduleId, u.slug)}?view=map`} title={`${reads ? 'Fills' : 'Sent from'}: ${tip}`}
            className={`inline-flex items-center gap-1 rounded-full border px-2 py-0.5 text-[11px] transition hover:-translate-y-0.5 hover:shadow-sm ${reads ? 'border-brand-200 text-brand-800 dark:border-brand-900 dark:text-brand-200' : 'border-amber-200 text-amber-900 dark:border-amber-900 dark:text-amber-200'}`}>
            {reads ? <Eye className="h-3 w-3" /> : <Zap className="h-3 w-3" />}
            <span className="font-medium">{u.pageTitle}</span>
            <span className="opacity-70">· {what}</span>
            <Share2 className="h-2.5 w-2.5 opacity-50" />
          </Link>
        )
      })}
    </div>
  )
}
