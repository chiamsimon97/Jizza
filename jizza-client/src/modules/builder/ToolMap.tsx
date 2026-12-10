import { useCallback, useLayoutEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { useQuery } from '@tanstack/react-query'
import {
  ArrowRight, Database, Eye, GitBranch, Loader2, MousePointerClick, Pencil, Plug, Plus, Sparkles, Workflow, X, Zap,
} from 'lucide-react'
import { modulesApi, type McpSource, type ToolOption } from '@/api/modules'
import type { Action, Component, PageDef, Source } from '../types'
import { KIND, make } from '../catalogue'
import { labelOf, newId } from '../logic'
import { moduleKeys } from '../hooks'
import { useSourcePreview } from './Inspector'
import { toolRole } from '../pages/DescribePage'
import type { BuilderAction } from './state'

/** Something a page part reads from or sends to. */
interface Node {
  key: string
  kind: 'mcp' | 'records' | 'api' | 'workflow' | 'sample'
  group: string
  label: string
  reads: boolean
  role: string
  tool?: ToolOption
  serverId?: string
  description?: string | null
}

/** One line on the map: a part reading from a tool, or one of its buttons sending to one. */
interface Edge {
  id: string
  node: string
  part: string
  role: 'reads' | 'sends'
  action?: Action
  fields: string[]
}

const nodeKeyOfSource = (s: Source | undefined) => {
  if (!s || s.kind === 'none') return null
  if (s.kind === 'mcp') return s.serverId && s.tool ? `mcp:${s.serverId}/${s.tool}` : null
  if (s.kind === 'records') return s.recordTypeId ? `records:${s.recordTypeId}` : null
  if (s.kind === 'api') return s.actionId ? `api:${s.actionId}` : null
  return 'sample:sample'
}

const nodeKeyOfAction = (a: Action) => {
  const t = a.target
  if (t.kind === 'mcp') return t.serverId && t.tool ? `mcp:${t.serverId}/${t.tool}` : null
  if (t.kind === 'record') return t.recordTypeId ? `records:${t.recordTypeId}` : null
  if (t.kind === 'workflow') return t.workflowId ? `workflow:${t.workflowId}` : null
  if (t.kind === 'api') return t.actionId ? `api:${t.actionId}` : null
  return null
}

/** A template in plain words: {{ row.symbol }} is "Symbol of the row". */
export function valueInWords(v: string): string {
  const m = /^\s*\{\{\s*([a-zA-Z_][\w.]*)\s*}}\s*$/.exec(v)
  if (!m) return v === '' ? 'nothing' : `"${v}"`
  const [head, ...rest] = m[1].split('.')
  const name = labelOf(rest.join('.') || head)
  if (head === 'row') return `${name} of the row`
  if (head === 'form') return `the answer to ${name}`
  if (head === 'filter') return `the page filter ${name}`
  return `${labelOf(m[1])} of the row`
}

/**
 * The page's wiring at a glance: every tool, list and workflow on the left, every part of the page
 * on the right, and a line for each read (solid) and each button that sends (dashed). Point at
 * anything to light up what it touches; click it to see the details and change them.
 */
export function ToolMap({ def, dispatch, onEdit, moduleId, slug }: {
  def: PageDef
  dispatch: (a: BuilderAction) => void
  onEdit: (componentId: string) => void
  moduleId: string
  slug: string
}) {
  const sources = useQuery({ queryKey: moduleKeys.sources, queryFn: modulesApi.sources, staleTime: 60_000 })
  const [hover, setHover] = useState<string | null>(null)
  const [picked, setPicked] = useState<string | null>(null)
  const [showAll, setShowAll] = useState(false)
  void moduleId; void slug

  const { nodes, edges } = useMemo(() => build(def, sources.data?.mcp ?? [], sources.data), [def, sources.data])
  const used = new Set(edges.map(e => e.node))
  const shown = nodes.filter(n => used.has(n.key) || showAll)
  const hiddenCount = nodes.filter(n => !used.has(n.key)).length

  // Positions for the lines, measured from the boxes themselves.
  const box = useRef<HTMLDivElement>(null)
  const refs = useRef(new Map<string, HTMLElement>())
  const [lines, setLines] = useState<{ id: string; d: string; e: Edge }[]>([])
  const setRef = useCallback((k: string) => (el: HTMLElement | null) => { if (el) refs.current.set(k, el); else refs.current.delete(k) }, [])
  const measure = useCallback(() => {
    const root = box.current
    if (!root) return
    const r0 = root.getBoundingClientRect()
    const out: { id: string; d: string; e: Edge }[] = []
    for (const e of edges) {
      const a = refs.current.get(`n:${e.node}`)
      const b = refs.current.get(e.role === 'sends' && e.action ? `a:${e.part}:${e.action.id}` : `p:${e.part}`)
      if (!a || !b) continue
      const ra = a.getBoundingClientRect()
      const rb = b.getBoundingClientRect()
      const x1 = ra.right - r0.left, y1 = ra.top + ra.height / 2 - r0.top
      const x2 = rb.left - r0.left, y2 = rb.top + rb.height / 2 - r0.top
      const dx = Math.max(40, (x2 - x1) / 2)
      out.push({ id: e.id, e, d: `M ${x1} ${y1} C ${x1 + dx} ${y1}, ${x2 - dx} ${y2}, ${x2} ${y2}` })
    }
    setLines(out)
  }, [edges])
  useLayoutEffect(() => {
    measure()
    const ro = new ResizeObserver(measure)
    if (box.current) ro.observe(box.current)
    window.addEventListener('resize', measure)
    return () => { ro.disconnect(); window.removeEventListener('resize', measure) }
  }, [measure, shown.length, picked])

  // What lights up: the thing pointed at (or picked) and everything it is wired to.
  const focus = hover ?? picked
  const lit = useMemo(() => {
    if (!focus) return null
    const s = new Set<string>([focus])
    for (const e of edges) {
      if (`n:${e.node}` === focus || `p:${e.part}` === focus || e.id === focus) {
        s.add(`n:${e.node}`); s.add(`p:${e.part}`); s.add(e.id)
        if (e.action) s.add(`a:${e.part}:${e.action.id}`)
      }
    }
    return s
  }, [focus, edges])
  const dim = (k: string) => (lit && !lit.has(k) ? 'opacity-30' : 'opacity-100')

  const addFrom = (n: Node) => {
    if (n.kind !== 'mcp' || !n.serverId || !n.tool) return
    const kind = n.reads ? 'table' : 'button'
    const c = make(kind, newId(kind, def.components.map(x => x.id)))
    if (n.reads) {
      c.title = n.label
      c.source = { kind: 'mcp', serverId: n.serverId, tool: n.tool.name }
    } else {
      c.title = ''
      c.actions = [{ ...c.actions[0], label: n.label, style: n.role === 'Moves money' || n.role === 'Deletes' ? 'danger' : 'primary', target: { kind: 'mcp', serverId: n.serverId, tool: n.tool.name }, inputs: {} }]
    }
    dispatch({ type: 'insert', component: c })
    setPicked(`p:${c.id}`)
  }

  const pickedNode = picked?.startsWith('n:') ? nodes.find(n => `n:${n.key}` === picked) : undefined
  const pickedPart = picked?.startsWith('p:') ? def.components.find(c => `p:${c.id}` === picked) : undefined
  const pickedEdge = picked && !pickedNode && !pickedPart ? edges.find(e => e.id === picked) : undefined

  if (sources.isLoading) return <div className="grid h-64 place-items-center"><Loader2 className="h-5 w-5 animate-spin text-brand-500" /></div>

  return (
    <div className="flex min-h-0 flex-1">
      <div className="min-w-0 flex-1 overflow-auto px-6 py-6" onClick={e => { if (e.target === e.currentTarget) setPicked(null) }}>
        <style>{'@keyframes mbflow{to{stroke-dashoffset:-24}}'}</style>
        <div className="mx-auto mb-4 flex max-w-5xl flex-wrap items-center gap-x-5 gap-y-1 text-xs text-gray-500">
          <span className="flex items-center gap-1.5"><svg width="28" height="8"><path d="M0 4 H28" stroke="rgb(99 102 241)" strokeWidth="2" /></svg>fills a part with data</span>
          <span className="flex items-center gap-1.5"><svg width="28" height="8"><path d="M0 4 H28" stroke="rgb(245 158 11)" strokeWidth="2" strokeDasharray="5 4" /></svg>a button sends to it (always asks first)</span>
          <span className="ml-auto">Point at anything to see what it touches. Click for details.</span>
        </div>
        <div ref={box} className="relative mx-auto grid max-w-5xl grid-cols-[minmax(0,1fr)_minmax(4rem,9rem)_minmax(0,1.2fr)]">
          <svg className="pointer-events-none absolute inset-0 h-full w-full overflow-visible" aria-hidden>
            <defs>
              <marker id="mb-arrow-r" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse"><path d="M 0 0 L 10 5 L 0 10 z" fill="rgb(99 102 241)" /></marker>
              <marker id="mb-arrow-s" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse"><path d="M 0 0 L 10 5 L 0 10 z" fill="rgb(245 158 11)" /></marker>
            </defs>
            {lines.map(({ id, d, e }) => {
              const on = lit?.has(id)
              const reads = e.role === 'reads'
              return (
                <path key={id} d={d} fill="none"
                  stroke={reads ? 'rgb(99 102 241)' : 'rgb(245 158 11)'}
                  strokeWidth={on ? 3 : 1.75}
                  strokeDasharray={reads ? (on ? '8 4' : undefined) : '6 5'}
                  markerEnd={reads ? 'url(#mb-arrow-r)' : undefined}
                  markerStart={reads ? undefined : 'url(#mb-arrow-s)'}
                  style={{ opacity: lit && !on ? 0.12 : 0.9, transition: 'opacity 150ms, stroke-width 150ms', animation: on ? 'mbflow 0.8s linear infinite' : undefined }} />
              )
            })}
          </svg>

          {/* Tools */}
          <div className="relative space-y-4">
            <h3 className="flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wide text-gray-400"><Plug className="h-3.5 w-3.5" />Your tools</h3>
            {groups(shown).map(([group, list]) => (
              <div key={group}>
                <p className="mb-1.5 text-xs font-medium text-gray-500">{group}</p>
                <div className="space-y-2">
                  {list.map(n => {
                    const k = `n:${n.key}`
                    const Icon = n.kind === 'records' ? Database : n.kind === 'workflow' ? Workflow : n.reads ? Eye : Zap
                    const uses = edges.filter(e => e.node === n.key).length
                    return (
                      <button key={n.key} ref={setRef(k)} type="button"
                        onMouseEnter={() => setHover(k)} onMouseLeave={() => setHover(null)} onFocus={() => setHover(k)} onBlur={() => setHover(null)}
                        onClick={() => setPicked(p => (p === k ? null : k))}
                        className={`flex w-full items-center gap-2 rounded-xl border bg-white px-3 py-2 text-left shadow-sm transition-all duration-150 hover:-translate-y-0.5 hover:shadow-md dark:bg-gray-900 ${dim(k)} ${picked === k ? 'ring-2 ring-brand-500' : ''} ${n.reads ? 'border-brand-200 dark:border-brand-900' : 'border-amber-200 dark:border-amber-900'} ${uses ? '' : 'border-dashed'}`}>
                        <span className={`grid h-7 w-7 shrink-0 place-items-center rounded-lg ${n.reads ? 'bg-brand-50 text-brand-600 dark:bg-brand-900/30' : 'bg-amber-50 text-amber-600 dark:bg-amber-900/30'}`}><Icon className="h-3.5 w-3.5" /></span>
                        <span className="min-w-0 flex-1">
                          <span className="block truncate text-sm font-medium text-gray-900 dark:text-gray-100">{n.label}</span>
                          <span className="block text-[11px] text-gray-500">{n.role}{uses ? ` · ${uses} use${uses > 1 ? 's' : ''}` : ' · not used yet'}</span>
                        </span>
                      </button>
                    )
                  })}
                </div>
              </div>
            ))}
            {!shown.length && <p className="rounded-xl border border-dashed border-gray-300 p-4 text-sm text-gray-500 dark:border-gray-700">No part on this page uses a tool yet. Show all tools to wire one in.</p>}
            {hiddenCount > 0 && (
              <button type="button" onClick={() => setShowAll(s => !s)} className="text-xs font-medium text-brand-600 hover:underline">
                {showAll ? 'Only the ones this page uses' : `Show ${hiddenCount} more tool${hiddenCount > 1 ? 's' : ''} you could use`}
              </button>
            )}
          </div>

          <div />

          {/* Parts */}
          <div className="relative space-y-2">
            <h3 className="flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wide text-gray-400"><GitBranch className="h-3.5 w-3.5" />This page</h3>
            {def.components.map(c => {
              const k = `p:${c.id}`
              const info = KIND[c.kind]
              const Icon = info?.icon ?? Sparkles
              const reads = edges.find(e => e.part === c.id && e.role === 'reads')
              const noData = info?.data && !reads && c.source?.kind !== 'sample'
              return (
                <div key={c.id} ref={setRef(k)} role="button" tabIndex={0}
                  onMouseEnter={() => setHover(k)} onMouseLeave={() => setHover(null)}
                  onClick={() => setPicked(p => (p === k ? null : k))}
                  onKeyDown={e => { if (e.key === 'Enter') setPicked(k) }}
                  className={`cursor-pointer rounded-xl border border-gray-200 bg-white px-3 py-2 shadow-sm transition-all duration-150 hover:shadow-md dark:border-gray-700 dark:bg-gray-900 ${dim(k)} ${picked === k ? 'ring-2 ring-brand-500' : ''}`}>
                  <div className="flex items-center gap-2">
                    <Icon className="h-4 w-4 shrink-0 text-gray-400" />
                    <span className="min-w-0 flex-1 truncate text-sm font-medium text-gray-900 dark:text-gray-100">{c.title || info?.label}</span>
                    <span className="text-[10px] uppercase tracking-wide text-gray-400">{info?.label}</span>
                  </div>
                  {reads && reads.fields.length > 0 && (
                    <div className="mt-1.5 flex flex-wrap gap-1">
                      {reads.fields.slice(0, 6).map(f => <span key={f} className="rounded bg-brand-50 px-1.5 py-0.5 text-[10px] text-brand-700 dark:bg-brand-900/30 dark:text-brand-200">{labelOf(f)}</span>)}
                      {reads.fields.length > 6 && <span className="text-[10px] text-gray-400">+{reads.fields.length - 6}</span>}
                    </div>
                  )}
                  {noData && <p className="mt-1 text-[11px] text-amber-600">No data picked yet</p>}
                  {c.actions.length > 0 && (
                    <div className="mt-2 space-y-1">
                      {c.actions.map(a => {
                        const ak = `a:${c.id}:${a.id}`
                        const goes = nodeKeyOfAction(a)
                        return (
                          <div key={a.id} ref={setRef(ak)} className={`flex items-center gap-1.5 rounded-md bg-gray-50 px-2 py-1 text-[11px] dark:bg-gray-800 ${dim(ak)}`}>
                            <MousePointerClick className="h-3 w-3 text-amber-500" />
                            <span className="font-medium">{a.label}</span>
                            <span className="text-gray-400">{placeWords(a.on)}</span>
                            {!goes && <span className="ml-auto text-amber-600">does nothing yet</span>}
                          </div>
                        )
                      })}
                    </div>
                  )}
                </div>
              )
            })}
            {!def.components.length && <p className="rounded-xl border border-dashed border-gray-300 p-4 text-sm text-gray-500 dark:border-gray-700">The page is empty. Add parts in Build, or add one from a tool here.</p>}
          </div>
        </div>
      </div>

      <aside className="w-80 shrink-0 overflow-y-auto border-l border-gray-200 bg-white p-4 dark:border-gray-800 dark:bg-gray-900">
        {pickedNode ? <NodeDetail n={pickedNode} edges={edges.filter(e => e.node === pickedNode.key)} def={def} onAdd={() => addFrom(pickedNode)} onPart={id => setPicked(`p:${id}`)} onClose={() => setPicked(null)} />
          : pickedPart ? <PartDetail c={pickedPart} edges={edges.filter(e => e.part === pickedPart.id)} nodes={nodes} onEdit={() => onEdit(pickedPart.id)} onNode={k => setPicked(`n:${k}`)} onClose={() => setPicked(null)} />
            : pickedEdge ? null : (
              <div className="space-y-3 text-sm text-gray-600 dark:text-gray-300">
                <p className="font-semibold text-gray-900 dark:text-gray-100">How this page uses your tools</p>
                <Stat n={edges.filter(e => e.role === 'reads').length} label="parts fill from a tool or list" />
                <Stat n={edges.filter(e => e.role === 'sends').length} label="buttons send to a tool, list or workflow" />
                <Stat n={new Set(edges.map(e => e.node)).size} label="different tools in use" />
                <p className="text-xs text-gray-500">Click a tool to see what it takes and gives back, and to add a part from it. Click a part to see each button's values and open it in the builder.</p>
              </div>
            )}
      </aside>
    </div>
  )
}

function Stat({ n, label }: { n: number; label: string }) {
  return <p className="flex items-baseline gap-2"><span className="text-2xl font-semibold tabular-nums text-gray-900 dark:text-gray-100">{n}</span><span className="text-xs text-gray-500">{label}</span></p>
}

function placeWords(on: Action['on']) {
  return { row: 'on each row', header: 'at the top', submit: 'sends the form', bulk: 'on picked rows', button: 'a button' }[on]
}

function Header({ icon, title, sub, onClose }: { icon: ReactNode; title: string; sub: string; onClose: () => void }) {
  return (
    <div className="mb-3 flex items-start gap-2">
      {icon}
      <div className="min-w-0 flex-1">
        <p className="truncate font-semibold text-gray-900 dark:text-gray-100">{title}</p>
        <p className="text-xs text-gray-500">{sub}</p>
      </div>
      <button type="button" aria-label="Close" onClick={onClose} className="rounded p-1 text-gray-400 hover:bg-gray-100 dark:hover:bg-gray-800"><X className="h-4 w-4" /></button>
    </div>
  )
}

function NodeDetail({ n, edges, def, onAdd, onPart, onClose }: { n: Node; edges: Edge[]; def: PageDef; onAdd: () => void; onPart: (id: string) => void; onClose: () => void }) {
  const source: Source | undefined = n.kind === 'mcp' && n.reads && n.serverId && n.tool ? { kind: 'mcp', serverId: n.serverId, tool: n.tool.name } : n.kind === 'records' ? { kind: 'records', recordTypeId: n.key.split(':')[1] } : undefined
  const [look, setLook] = useState(false)
  const preview = useSourcePreview(look ? source : undefined)
  const inputs = schemaInputs(n.tool?.inputSchema)
  return (
    <div className="animate-fade-in">
      <Header onClose={onClose} title={n.label} sub={`${n.group} · ${n.role}`}
        icon={<span className={`grid h-8 w-8 shrink-0 place-items-center rounded-lg ${n.reads ? 'bg-brand-50 text-brand-600' : 'bg-amber-50 text-amber-600'}`}>{n.reads ? <Eye className="h-4 w-4" /> : <Zap className="h-4 w-4" />}</span>} />
      {n.description && <p className="mb-3 text-sm text-gray-600 dark:text-gray-300">{n.description}</p>}

      {inputs.length > 0 && (
        <section className="mb-4">
          <p className="mb-1.5 text-xs font-semibold uppercase tracking-wide text-gray-400">It takes</p>
          <ul className="space-y-1">
            {inputs.map(i => {
              const fills = edges.filter(e => e.action).map(e => ({ e, v: e.action!.inputs[i.name] })).filter(x => x.v !== undefined)
              return (
                <li key={i.name} className="rounded-lg bg-gray-50 px-2.5 py-1.5 text-xs dark:bg-gray-800">
                  <span className="font-medium">{labelOf(i.name)}</span>{i.required && <span className="text-red-500"> *</span>}
                  <span className="text-gray-400"> · {i.type}</span>
                  {fills.map(({ e, v }) => (
                    <span key={e.id} className="mt-0.5 flex items-center gap-1 text-gray-600 dark:text-gray-300"><ArrowRight className="h-3 w-3 text-amber-500" />{valueInWords(v)} <span className="text-gray-400">({e.action!.label})</span></span>
                  ))}
                  {!fills.length && i.required && edges.some(e => e.action) && <span className="mt-0.5 block text-amber-600">No button fills this yet</span>}
                </li>
              )
            })}
          </ul>
        </section>
      )}

      {source && (
        <section className="mb-4">
          <p className="mb-1.5 text-xs font-semibold uppercase tracking-wide text-gray-400">It gives back</p>
          {!look ? <button type="button" onClick={() => setLook(true)} className="text-xs font-medium text-brand-600 hover:underline">Run it once to see its fields</button>
            : preview.isLoading ? <p className="flex items-center gap-1.5 text-xs text-gray-500"><Loader2 className="h-3 w-3 animate-spin" />Asking {n.group}…</p>
              : preview.error ? <p className="text-xs text-red-600">{preview.error.message}</p>
                : (
                  <div className="flex flex-wrap gap-1">
                    {preview.data?.fields.map(f => {
                      const users = def.components.filter(c => edges.some(e => e.part === c.id && e.role === 'reads' && e.fields.includes(f.name)))
                      return <span key={f.name} title={users.length ? `Shown in ${users.map(u => u.title).join(', ')}` : 'Not shown yet'}
                        className={`rounded px-1.5 py-0.5 text-[11px] ${users.length ? 'bg-brand-500 text-white' : 'bg-gray-100 text-gray-600 dark:bg-gray-800 dark:text-gray-300'}`}>{f.label}</span>
                    })}
                    <p className="mt-1 w-full text-[11px] text-gray-400">{preview.data?.rows.length ?? 0} rows now. Coloured fields are on this page.</p>
                  </div>
                )}
        </section>
      )}

      <section className="mb-4">
        <p className="mb-1.5 text-xs font-semibold uppercase tracking-wide text-gray-400">Used by</p>
        {edges.length ? (
          <ul className="space-y-1">
            {edges.map(e => {
              const c = def.components.find(x => x.id === e.part)
              return (
                <li key={e.id}>
                  <button type="button" onClick={() => onPart(e.part)} className="flex w-full items-center gap-1.5 rounded-lg px-2 py-1 text-left text-xs hover:bg-gray-50 dark:hover:bg-gray-800">
                    {e.role === 'reads' ? <Eye className="h-3 w-3 text-brand-500" /> : <Zap className="h-3 w-3 text-amber-500" />}
                    <span className="font-medium">{c?.title || KIND[c?.kind ?? 'table']?.label}</span>
                    <span className="text-gray-400">{e.role === 'reads' ? 'shows its rows' : `“${e.action?.label}” sends to it`}</span>
                  </button>
                </li>
              )
            })}
          </ul>
        ) : <p className="text-xs text-gray-500">Nothing on this page yet.</p>}
      </section>

      {n.kind === 'mcp' && (
        <button type="button" onClick={onAdd}
          className="inline-flex w-full items-center justify-center gap-1.5 rounded-lg bg-brand-500 px-3 py-2 text-sm font-medium text-white transition hover:bg-brand-600 active:scale-95">
          <Plus className="h-4 w-4" />{n.reads ? 'Add a table of it' : 'Add a button for it'}
        </button>
      )}
    </div>
  )
}

function PartDetail({ c, edges, nodes, onEdit, onNode, onClose }: { c: Component; edges: Edge[]; nodes: Node[]; onEdit: () => void; onNode: (k: string) => void; onClose: () => void }) {
  const info = KIND[c.kind]
  const Icon = info?.icon ?? Sparkles
  const reads = edges.find(e => e.role === 'reads')
  const readNode = reads && nodes.find(n => n.key === reads.node)
  return (
    <div className="animate-fade-in">
      <Header onClose={onClose} title={c.title || info?.label || c.kind} sub={info?.label ?? c.kind}
        icon={<span className="grid h-8 w-8 shrink-0 place-items-center rounded-lg bg-gray-100 text-gray-600 dark:bg-gray-800"><Icon className="h-4 w-4" /></span>} />
      <section className="mb-4">
        <p className="mb-1.5 text-xs font-semibold uppercase tracking-wide text-gray-400">Its data</p>
        {readNode ? (
          <button type="button" onClick={() => onNode(readNode.key)} className="flex w-full items-center gap-2 rounded-lg border border-brand-200 px-2.5 py-1.5 text-left text-xs hover:bg-brand-50 dark:border-brand-900 dark:hover:bg-brand-900/20">
            <Eye className="h-3.5 w-3.5 text-brand-500" /><span className="font-medium">{readNode.label}</span><span className="text-gray-400">{readNode.group}</span>
          </button>
        ) : <p className="text-xs text-gray-500">{info?.data ? 'None picked yet.' : 'This part shows no rows.'}</p>}
        {reads && reads.fields.length > 0 && (
          <div className="mt-2 flex flex-wrap gap-1">{reads.fields.map(f => <span key={f} className="rounded bg-brand-50 px-1.5 py-0.5 text-[11px] text-brand-700 dark:bg-brand-900/30 dark:text-brand-200">{labelOf(f)}</span>)}</div>
        )}
      </section>
      {c.actions.length > 0 && (
        <section className="mb-4">
          <p className="mb-1.5 text-xs font-semibold uppercase tracking-wide text-gray-400">Its buttons</p>
          <ul className="space-y-2">
            {c.actions.map(a => {
              const e = edges.find(x => x.action?.id === a.id)
              const target = e && nodes.find(n => n.key === e.node)
              return (
                <li key={a.id} className="rounded-lg border border-amber-200 p-2.5 text-xs dark:border-amber-900">
                  <p className="flex items-center gap-1.5 font-medium"><MousePointerClick className="h-3.5 w-3.5 text-amber-500" />{a.label}<span className="font-normal text-gray-400">{placeWords(a.on)}</span></p>
                  {target ? (
                    <button type="button" onClick={() => onNode(target.key)} className="mt-1 flex items-center gap-1 text-gray-600 hover:underline dark:text-gray-300">
                      <ArrowRight className="h-3 w-3 text-amber-500" />{target.label} <span className="text-gray-400">({target.group})</span>
                    </button>
                  ) : <p className="mt-1 text-amber-600">Sends nowhere yet</p>}
                  {Object.entries(a.inputs).length > 0 && (
                    <table className="mt-1.5 w-full">
                      <tbody>
                        {Object.entries(a.inputs).map(([k, v]) => (
                          <tr key={k}><td className="py-0.5 pr-2 align-top font-medium">{labelOf(k)}</td><td className="py-0.5 text-gray-600 dark:text-gray-300">{valueInWords(v)}</td></tr>
                        ))}
                      </tbody>
                    </table>
                  )}
                  <p className="mt-1 text-[11px] text-gray-400">{a.confirm || (target && !target.reads) ? 'Asks you before it runs' : 'Runs straight away'}</p>
                </li>
              )
            })}
          </ul>
        </section>
      )}
      <button type="button" onClick={onEdit}
        className="inline-flex w-full items-center justify-center gap-1.5 rounded-lg border border-gray-300 px-3 py-2 text-sm font-medium transition hover:bg-gray-50 active:scale-95 dark:border-gray-700 dark:hover:bg-gray-800">
        <Pencil className="h-4 w-4" />Change it in Build
      </button>
    </div>
  )
}

function schemaInputs(schema: unknown): { name: string; type: string; required: boolean }[] {
  const s = schema as { properties?: Record<string, { type?: string }>; required?: string[] } | undefined
  if (!s?.properties) return []
  const req = new Set(s.required ?? [])
  return Object.entries(s.properties).map(([name, p]) => ({ name, type: p?.type ?? 'text', required: req.has(name) }))
}

function groups(nodes: Node[]): [string, Node[]][] {
  const m = new Map<string, Node[]>()
  for (const n of nodes) m.set(n.group, [...(m.get(n.group) ?? []), n])
  return [...m.entries()]
}

/** Every tool the person has (and lists and workflows the page names), and the page's lines to them. */
function build(def: PageDef, servers: McpSource[], all: Awaited<ReturnType<typeof modulesApi.sources>> | undefined): { nodes: Node[]; edges: Edge[] } {
  const nodes = new Map<string, Node>()
  for (const s of servers) {
    for (const t of s.tools) {
      const role = toolRole(t)
      nodes.set(`mcp:${s.serverId}/${t.name}`, { key: `mcp:${s.serverId}/${t.name}`, kind: 'mcp', group: s.name, label: t.label, reads: role.reads, role: role.label, tool: t, serverId: s.serverId, description: t.description })
    }
  }
  for (const r of all?.recordTypes ?? []) {
    nodes.set(`records:${r.id}`, { key: `records:${r.id}`, kind: 'records', group: 'Lists Jizza keeps', label: r.name, reads: true, role: `${r.rows} rows`, description: null })
  }
  for (const w of all?.workflows ?? []) {
    nodes.set(`workflow:${w.id}`, { key: `workflow:${w.id}`, kind: 'workflow', group: 'Workflows', label: w.name, reads: false, role: 'Starts a run', description: null })
  }
  for (const a of all?.api ?? []) {
    for (const x of a.actions) nodes.set(`api:${x.actionId}`, { key: `api:${x.actionId}`, kind: 'api', group: a.name, label: x.label, reads: x.reads, role: x.reads ? 'Shows data' : 'Changes things', description: x.description })
  }
  const edges: Edge[] = []
  for (const c of def.components) {
    const sk = nodeKeyOfSource(c.source)
    if (sk) {
      if (!nodes.has(sk)) nodes.set(sk, { key: sk, kind: sk.startsWith('sample') ? 'sample' : 'mcp', group: sk.startsWith('sample') ? 'Made-up rows' : 'Not found', label: sk.startsWith('sample') ? 'Sample rows' : c.source?.tool ?? 'Unknown', reads: true, role: sk.startsWith('sample') ? 'For trying out' : 'Missing tool' })
      edges.push({ id: `r:${c.id}`, node: sk, part: c.id, role: 'reads', fields: fieldsOf(c) })
    }
    for (const a of c.actions) {
      const ak = nodeKeyOfAction(a)
      if (!ak) continue
      if (!nodes.has(ak)) nodes.set(ak, { key: ak, kind: 'mcp', group: 'Not found', label: a.target.tool ?? a.label, reads: false, role: 'Missing tool' })
      edges.push({ id: `s:${c.id}:${a.id}`, node: ak, part: c.id, role: 'sends', action: a, fields: Object.keys(a.inputs) })
    }
  }
  return { nodes: [...nodes.values()], edges }
}

function fieldsOf(c: Component): string[] {
  const out = new Set<string>(c.fields.filter(f => !f.hidden).map(f => f.field))
  const o = c.options ?? {}
  for (const k of ['valueField', 'labelField', 'xField', 'statusField', 'dateField', 'whenField'] as const) if (typeof o[k] === 'string' && o[k]) out.add(o[k] as string)
  if (c.helpers?.groupBy) out.add(c.helpers.groupBy)
  return [...out]
}
