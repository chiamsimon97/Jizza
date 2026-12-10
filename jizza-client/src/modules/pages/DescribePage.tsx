import { useEffect, useMemo, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  ArrowRight, Check, ChevronDown, Eye, Loader2, Pencil, Plug, RotateCcw, Sparkles, Wand2, Zap,
} from 'lucide-react'
import { agentsApi } from '@/api/agents'
import { modulesApi, type GenerateResult, type McpSource, type ToolOption, type ToolPick, type Wire } from '@/api/modules'
import { ApiError } from '@/lib/api'
import { Button } from '@/components/ui/Button'
import { KIND } from '../catalogue'
import { builderLink, moduleKeys } from '../hooks'

const pickKey = (p: ToolPick) => `${p.serverId}/${p.tool}`

/** Words for what a tool does, from its kind of action. */
export function toolRole(t: ToolOption): { reads: boolean; label: string } {
  if (t.reads) return { reads: true, label: 'Shows data' }
  const by: Record<string, string> = { MONEY: 'Moves money', DELETE: 'Deletes', CREATE: 'Adds', UPDATE: 'Changes', DRAFT: 'Drafts', SEND: 'Sends' }
  return { reads: false, label: by[t.actionType] ?? 'Changes things' }
}

/** Example requests built from the person's own tools, so a click gives a sensible start. */
function examples(servers: McpSource[]): string[] {
  const out: string[] = []
  for (const s of servers) {
    const read = s.tools.find(t => t.reads)
    const write = s.tools.find(t => !t.reads)
    if (read && write) out.push(`Show my ${read.label.toLowerCase()} from ${s.name} as a table with totals on top, and a ${write.label.toLowerCase()} button on each row`)
    else if (read) out.push(`A dashboard of my ${read.label.toLowerCase()} from ${s.name}: numbers on top, a chart and a searchable list`)
    if (out.length >= 3) break
  }
  if (!out.length) out.push('A page of my reading list with a board by status and a form to add a book')
  return out
}

/** The steps shown while Jizza works. They follow the real order of the work on the server. */
function stepsFor(picked: ToolOption[]): string[] {
  const read = picked.filter(t => t.reads).slice(0, 2).map(t => t.label)
  return [
    'Reading your tools',
    read.length ? `Trying ${read.join(' and ')} to see its fields` : 'Looking at what your tools give back',
    'Laying out the page',
    'Checking every button asks you first',
  ]
}

/**
 * Describe a page: the person says what they want and picks the connector tools; Jizza builds a
 * draft from the fixed parts, bound to those tools. Nothing is published until they keep it.
 */
export function DescribePage({ agentId: fixedAgent, initialPrompt = '', initialTools = [], onBuilt, autoFocus = true }: {
  agentId?: string
  initialPrompt?: string
  initialTools?: ToolPick[]
  onBuilt?: (r: GenerateResult) => void
  autoFocus?: boolean
}) {
  const nav = useNavigate()
  const qc = useQueryClient()
  const sources = useQuery({ queryKey: ['modules', 'sources'], queryFn: modulesApi.sources })
  const agents = useQuery({ queryKey: ['agents'], queryFn: () => agentsApi.list(), enabled: !fixedAgent })
  const [agentId, setAgentId] = useState(fixedAgent ?? '')
  const [prompt, setPrompt] = useState(initialPrompt)
  const [picked, setPicked] = useState<Set<string>>(() => new Set(initialTools.map(pickKey)))
  const [open, setOpen] = useState<Set<string>>(() => new Set(initialTools.map(t => t.serverId)))
  const [step, setStep] = useState(0)
  const [error, setError] = useState<string | null>(null)
  const [result, setResult] = useState<GenerateResult | null>(null)
  const servers = sources.data?.mcp ?? []

  // Pick the agent whose area fits the first connector (Kai for Kite and so on) only when nothing is chosen.
  useEffect(() => {
    if (fixedAgent || agentId || !agents.data?.length) return
    const jizza = agents.data.find(a => a.orchestrator) ?? agents.data[0]
    setAgentId(jizza.id)
  }, [agents.data, agentId, fixedAgent])

  const pickedTools = useMemo(() => servers.flatMap(s => s.tools.filter(t => picked.has(`${s.serverId}/${t.name}`))), [servers, picked])
  const steps = stepsFor(pickedTools.length ? pickedTools : servers.flatMap(s => s.tools))

  const build = useMutation({
    mutationFn: () => modulesApi.generate({
      agentId: fixedAgent ?? agentId,
      prompt: prompt.trim(),
      tools: [...picked].map(k => { const [serverId, ...rest] = k.split('/'); return { serverId, tool: rest.join('/') } }),
    }),
    onMutate: () => { setError(null); setResult(null); setStep(0) },
    onSuccess: r => {
      setResult(r)
      void qc.invalidateQueries({ queryKey: moduleKeys.all })
      onBuilt?.(r)
    },
    onError: e => setError(e instanceof ApiError ? e.message : 'Jizza could not build that page just now'),
  })

  // Walk through the steps while the server works; the last one waits for the answer.
  useEffect(() => {
    if (!build.isPending) return
    const t = window.setInterval(() => setStep(s => Math.min(s + 1, steps.length - 1)), 1600)
    return () => window.clearInterval(t)
  }, [build.isPending, steps.length])

  const toggle = (serverId: string, tool: string) => setPicked(p => {
    const n = new Set(p)
    const k = `${serverId}/${tool}`
    if (n.has(k)) n.delete(k); else n.add(k)
    return n
  })
  const toggleServer = (s: McpSource) => setPicked(p => {
    const n = new Set(p)
    const all = s.tools.every(t => n.has(`${s.serverId}/${t.name}`))
    s.tools.forEach(t => (all ? n.delete(`${s.serverId}/${t.name}`) : n.add(`${s.serverId}/${t.name}`)))
    return n
  })

  if (result) return <Built result={result} onAgain={() => { setResult(null); build.reset() }} onOpen={() => nav(result.link)} />

  if (build.isPending) {
    return (
      <div className="py-6" aria-live="polite">
        <div className="mx-auto mb-5 grid h-14 w-14 place-items-center rounded-2xl bg-gradient-to-br from-brand-500 to-violet-500 text-white shadow-glow">
          <Wand2 className="h-7 w-7 animate-pulse" />
        </div>
        <ol className="mx-auto max-w-sm space-y-2.5">
          {steps.map((s, i) => (
            <li key={s} className={`flex items-center gap-2.5 text-sm transition-all duration-500 ${i <= step ? 'opacity-100' : 'translate-y-1 opacity-30'}`}>
              <span className={`grid h-5 w-5 shrink-0 place-items-center rounded-full ${i < step ? 'bg-emerald-500 text-white' : i === step ? 'bg-brand-100 text-brand-600 dark:bg-brand-900/40' : 'bg-gray-100 dark:bg-gray-800'}`}>
                {i < step ? <Check className="h-3 w-3" /> : i === step ? <Loader2 className="h-3 w-3 animate-spin" /> : null}
              </span>
              {s}
            </li>
          ))}
        </ol>
      </div>
    )
  }

  return (
    <form className="space-y-4" onSubmit={e => { e.preventDefault(); if (prompt.trim().length >= 4) build.mutate() }}>
      <div className="relative">
        <textarea value={prompt} onChange={e => setPrompt(e.target.value)} autoFocus={autoFocus} rows={3}
          placeholder="What should the page show and do? For example: my Zerodha holdings with the total on top, a chart by sector, and a Sell button on each row."
          onKeyDown={e => { if (e.key === 'Enter' && (e.metaKey || e.ctrlKey)) { e.preventDefault(); if (prompt.trim().length >= 4) build.mutate() } }}
          className="w-full resize-none rounded-xl border border-gray-300 bg-white px-3.5 py-3 pr-10 text-sm shadow-sm outline-none transition focus:border-brand-500 focus:ring-4 focus:ring-brand-500/15 dark:border-gray-700 dark:bg-gray-900" />
        <Sparkles className="pointer-events-none absolute right-3 top-3 h-4 w-4 text-brand-400" />
      </div>
      {!prompt && servers.length > 0 && (
        <div className="flex flex-wrap gap-1.5">
          {examples(servers).map(x => (
            <button key={x} type="button" onClick={() => setPrompt(x)}
              className="rounded-full border border-dashed border-brand-300 px-2.5 py-1 text-left text-xs text-brand-700 transition hover:border-solid hover:bg-brand-50 dark:border-brand-800 dark:text-brand-300 dark:hover:bg-brand-900/20">
              {x}
            </button>
          ))}
        </div>
      )}

      <fieldset>
        <legend className="mb-1.5 flex w-full items-center gap-2 text-sm font-medium">
          <Plug className="h-4 w-4 text-gray-400" />Tools to use
          <span className="ml-auto text-xs font-normal text-gray-500">{picked.size ? `${picked.size} picked` : 'None picked: Jizza may use any of them'}</span>
        </legend>
        {sources.isLoading ? <div className="h-16 animate-pulse rounded-xl bg-gray-100 dark:bg-gray-800" />
          : !servers.length ? (
            <p className="rounded-xl border border-dashed border-gray-300 p-3 text-sm text-gray-500 dark:border-gray-700">
              No connectors yet. <Link to="/connectors" className="font-medium text-brand-600 underline">Add one</Link>, or describe a page on a list Jizza keeps for you.
            </p>
          ) : (
            <div className="max-h-64 space-y-1.5 overflow-y-auto pr-1">
              {servers.map(s => {
                const isOpen = open.has(s.serverId)
                const count = s.tools.filter(t => picked.has(`${s.serverId}/${t.name}`)).length
                return (
                  <div key={s.serverId} className="rounded-xl border border-gray-200 dark:border-gray-700">
                    <div className="flex items-center gap-2 px-3 py-2">
                      <button type="button" onClick={() => setOpen(o => { const n = new Set(o); if (n.has(s.serverId)) n.delete(s.serverId); else n.add(s.serverId); return n })}
                        aria-expanded={isOpen} className="flex min-w-0 flex-1 items-center gap-2 text-left text-sm font-medium">
                        <ChevronDown className={`h-4 w-4 shrink-0 text-gray-400 transition-transform ${isOpen ? '' : '-rotate-90'}`} />
                        <span className="truncate">{s.name}</span>
                        {!s.ready && <span className="rounded-full bg-amber-50 px-1.5 text-[10px] text-amber-700">sign in first</span>}
                        <span className="text-xs font-normal text-gray-400">{s.tools.length} tools</span>
                        {count > 0 && <span className="rounded-full bg-brand-500 px-1.5 text-[10px] font-semibold text-white">{count}</span>}
                      </button>
                      <button type="button" onClick={() => toggleServer(s)} className="text-xs text-brand-600 hover:underline">
                        {s.tools.every(t => picked.has(`${s.serverId}/${t.name}`)) ? 'None' : 'All'}
                      </button>
                    </div>
                    {isOpen && (
                      <div className="flex flex-wrap gap-1.5 border-t border-gray-100 px-3 py-2.5 animate-fade-in dark:border-gray-800">
                        {s.tools.map(t => {
                          const on = picked.has(`${s.serverId}/${t.name}`)
                          const role = toolRole(t)
                          return (
                            <button key={t.name} type="button" onClick={() => toggle(s.serverId, t.name)} aria-pressed={on} title={t.description ?? undefined}
                              className={`group inline-flex items-center gap-1.5 rounded-full border px-2.5 py-1 text-xs transition active:scale-95 ${on
                                ? role.reads ? 'border-brand-500 bg-brand-50 text-brand-800 dark:bg-brand-900/30 dark:text-brand-100' : 'border-amber-500 bg-amber-50 text-amber-900 dark:bg-amber-900/30 dark:text-amber-100'
                                : 'border-gray-200 text-gray-700 hover:border-gray-300 dark:border-gray-700 dark:text-gray-300'}`}>
                              {role.reads ? <Eye className="h-3 w-3" /> : <Zap className="h-3 w-3" />}
                              {t.label}
                              <span className={`text-[10px] ${on ? 'opacity-80' : 'text-gray-400'}`}>{role.reads ? 'shows data' : 'button'}</span>
                            </button>
                          )
                        })}
                      </div>
                    )}
                  </div>
                )
              })}
            </div>
          )}
        <p className="mt-1.5 text-xs text-gray-500">
          <Eye className="mr-1 inline h-3 w-3" />Tools that read fill tables, numbers and charts. <Zap className="mx-1 inline h-3 w-3" />Tools that change things become buttons, and they always ask you first.
        </p>
      </fieldset>

      {!fixedAgent && (
        <label className="flex items-center gap-2 text-sm">
          <span className="font-medium">Agent that keeps it</span>
          <select value={agentId} onChange={e => setAgentId(e.target.value)}
            className="rounded-lg border border-gray-300 bg-white px-2.5 py-1.5 text-sm outline-none focus:border-brand-500 focus:ring-2 focus:ring-brand-500/20 dark:border-gray-700 dark:bg-gray-900">
            {agents.data?.filter(a => a.enabled !== false).map(a => <option key={a.id} value={a.id}>{a.name}</option>)}
          </select>
          <span className="text-xs text-gray-500">The page goes in this agent's area.</span>
        </label>
      )}
      {error && <p className="rounded-lg bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950/40 dark:text-red-300">{error}</p>}
      <div className="flex items-center justify-end gap-2">
        <span className="mr-auto text-xs text-gray-400">Ctrl + Enter to build</span>
        <Button type="submit" disabled={prompt.trim().length < 4 || (!fixedAgent && !agentId)}><Wand2 className="h-4 w-4" />Build a draft</Button>
      </div>
    </form>
  )
}

/** What Jizza built: which tool feeds which part, what to check, and the way to the draft. */
function Built({ result, onAgain, onOpen }: { result: GenerateResult; onAgain: () => void; onOpen: () => void }) {
  return (
    <div className="space-y-4 animate-fade-in">
      <div className="flex items-start gap-3 rounded-xl bg-emerald-50 px-4 py-3 dark:bg-emerald-950/30">
        <Check className="mt-0.5 h-5 w-5 shrink-0 text-emerald-600" />
        <div>
          <p className="text-sm font-semibold text-emerald-900 dark:text-emerald-100">"{result.title}" is ready as a draft</p>
          <p className="text-xs text-emerald-800/80 dark:text-emerald-200/80">Nobody else sees it, and nothing runs until you press a button and say yes. Keep it when it looks right.</p>
        </div>
      </div>
      <WireList wires={result.wires} />
      {(result.notes.length > 0 || result.notReadyToKeep) && (
        <ul className="space-y-1 text-sm text-gray-700 dark:text-gray-300">
          {result.notes.map(n => <li key={n} className="flex gap-2"><span className="mt-2 h-1 w-1 shrink-0 rounded-full bg-gray-400" />{n}</li>)}
          {result.notReadyToKeep && <li className="flex gap-2 text-amber-700"><span className="mt-2 h-1 w-1 shrink-0 rounded-full bg-amber-500" />Before you keep it: {result.notReadyToKeep}</li>}
        </ul>
      )}
      <div className="flex flex-wrap items-center justify-end gap-2">
        <Button variant="ghost" onClick={onAgain}><RotateCcw className="h-4 w-4" />Describe another</Button>
        <Link to={builderLink(result.moduleId, result.slug)} className="inline-flex items-center gap-1.5 rounded-lg border border-gray-300 px-3 py-2 text-sm font-medium hover:bg-gray-50 dark:border-gray-700 dark:hover:bg-gray-800"><Pencil className="h-4 w-4" />Change it</Link>
        <Button onClick={onOpen}>Review the draft<ArrowRight className="h-4 w-4" /></Button>
      </div>
    </div>
  )
}

/** Tool → part lines for a result card, one line per tool and direction. */
export function WireList({ wires }: { wires: Wire[] }) {
  if (!wires.length) return null
  const lines = new Map<string, { role: Wire['role']; serverName: string; tool: string; parts: Wire[] }>()
  for (const w of wires) {
    const k = `${w.role}|${w.serverName}|${w.tool}`
    const line = lines.get(k) ?? { role: w.role, serverName: w.serverName, tool: w.tool, parts: [] }
    line.parts.push(w)
    lines.set(k, line)
  }
  return (
    <div className="rounded-xl border border-gray-200 p-3 dark:border-gray-700">
      <p className="mb-2 text-xs font-semibold uppercase tracking-wide text-gray-400">How your tools are wired in</p>
      <ul className="space-y-2">
        {[...lines.values()].map((l, i) => {
          const reads = l.role === 'reads'
          return (
            <li key={i} className="flex items-start gap-2 animate-fade-in" style={{ animationDelay: `${i * 80}ms` }}>
              <span className={`inline-flex shrink-0 items-center gap-1 rounded-full px-2 py-0.5 text-xs font-medium ${reads ? 'bg-brand-50 text-brand-800 dark:bg-brand-900/30 dark:text-brand-100' : 'bg-amber-50 text-amber-900 dark:bg-amber-900/30 dark:text-amber-100'}`}>
                {reads ? <Eye className="h-3 w-3" /> : <Zap className="h-3 w-3" />}{l.serverName} · {l.tool}
              </span>
              <span className={`mt-1 shrink-0 text-[11px] ${reads ? 'text-brand-500' : 'text-amber-600'}`}>{reads ? 'fills' : 'gets sent from'}</span>
              <span className="flex flex-wrap gap-1">
                {l.parts.map(w => {
                  const Icon = KIND[w.kind as keyof typeof KIND]?.icon ?? Sparkles
                  return (
                    <span key={w.componentId} title={w.fields.length ? `${reads ? 'Shows' : 'Sends'} ${w.fields.join(', ')}` : undefined}
                      className="inline-flex items-center gap-1 rounded-full bg-gray-100 px-2 py-0.5 text-xs dark:bg-gray-800"><Icon className="h-3 w-3 text-gray-500" />{w.title}</span>
                  )
                })}
              </span>
            </li>
          )
        })}
      </ul>
    </div>
  )
}
