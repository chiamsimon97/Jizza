import { useMemo, useState, type Dispatch } from 'react'
import { useQuery } from '@tanstack/react-query'
import {
  Bot, Database, Eye, EyeOff, FlaskConical, GripVertical, Lock, Plus, Plug, RefreshCw, Sparkles, Trash2, Webhook, Workflow, X,
} from 'lucide-react'
import { modulesApi, recordTypesApi, type Preview, type Sources } from '@/api/modules'
import { ApiError } from '@/lib/api'
import { KIND } from '../catalogue'
import { labelOf } from '../logic'
import type { Action, ActionPlace, Component, FieldRef, Format, Helpers, PageDef, Source, SourceKind, TargetKind } from '../types'
import { moduleKeys } from '../hooks'
import type { BuilderAction } from './state'
import { FieldSelect, Labelled, Section, Seg, Toggle, inputCls } from './atoms'

type Tab = 'data' | 'show' | 'look' | 'buttons' | 'more'

const FORMATS: { value: Format; label: string }[] = [
  { value: 'text', label: 'Text' }, { value: 'number', label: 'Number' }, { value: 'money', label: 'Money' },
  { value: 'percent', label: 'Percent' }, { value: 'date', label: 'Date' }, { value: 'datetime', label: 'Date and time' },
  { value: 'relative', label: '"2 days ago"' }, { value: 'boolean', label: 'Yes or no' }, { value: 'badge', label: 'Badge' },
  { value: 'url', label: 'Link' }, { value: 'email', label: 'Email' }, { value: 'image', label: 'Picture' },
]

const SLOTS: Record<string, string[]> = {
  cards: ['title', 'subtitle', 'value', 'badge', 'image'],
  list: ['title', 'subtitle', 'meta', 'badge'],
}

export function useSourcePreview(source: Source | undefined) {
  const ready = !!source && source.kind !== 'none' && (source.kind !== 'mcp' || !!source.tool) && (source.kind !== 'api' || !!source.actionId)
    && (source.kind !== 'records' || !!source.recordTypeId)
  return useQuery<Preview, Error>({
    queryKey: ['module-preview', source],
    queryFn: () => modulesApi.preview(source!),
    enabled: ready && source?.kind !== 'sample',
    staleTime: 60_000,
    retry: false,
  })
}

/** Every field a part's data has, from a quick look at the source (or the sample rows). */
export function useFieldsOf(c: Component | undefined) {
  const preview = useSourcePreview(c?.source)
  return useMemo(() => {
    const out = new Map<string, { name: string; label: string; format: Format }>()
    if (c?.source?.kind === 'sample') {
      for (const r of c.source.rows ?? []) for (const k of Object.keys(r)) if (!out.has(k)) out.set(k, { name: k, label: labelOf(k), format: guessFormat(k, r[k]) })
    }
    for (const g of preview.data?.fields ?? []) out.set(g.name, { name: g.name, label: g.label, format: (g.format as Format) ?? 'text' })
    for (const f of c?.fields ?? []) if (!out.has(f.field)) out.set(f.field, { name: f.field, label: f.label, format: f.format })
    out.delete('_id')
    return { fields: [...out.values()], preview }
  }, [c?.source, c?.fields, preview])
}

function guessFormat(name: string, v: unknown): Format {
  if (typeof v === 'number') return /price|amount|value|cost|total|pnl|balance|salary/i.test(name) ? 'money' : /percent|pct|change/i.test(name) ? 'percent' : 'number'
  if (typeof v === 'boolean') return 'boolean'
  if (typeof v === 'string' && /^\d{4}-\d{2}-\d{2}/.test(v)) return v.length > 10 ? 'datetime' : 'date'
  if (typeof v === 'string' && /^https?:\/\//.test(v)) return 'url'
  return 'text'
}

/** Everything about the part that is picked, in plain words. */
export function Inspector({ c, def, dispatch }: { c: Component; def: PageDef; dispatch: Dispatch<BuilderAction> }) {
  const info = KIND[c.kind]
  const tabs: { id: Tab; label: string }[] = [
    ...(info.data || c.kind === 'filterbar' ? [{ id: 'data' as Tab, label: 'Data' }] : []),
    ...(['section', 'button'].includes(c.kind) ? [] : [{ id: 'show' as Tab, label: c.kind === 'form' ? 'Questions' : 'Show' }]),
    { id: 'look', label: 'Look' },
    ...(['section', 'text', 'alert', 'stat', 'chart', 'filterbar'].includes(c.kind) ? [] : [{ id: 'buttons' as Tab, label: 'Buttons' }]),
    { id: 'more', label: 'More' },
  ]
  const [tab, setTab] = useState<Tab>(tabs[0].id)
  const current = tabs.some(t => t.id === tab) ? tab : tabs[0].id
  const set = (patch: Partial<Component>, key?: string) => dispatch({ type: 'update', id: c.id, patch, key })
  const Icon = info.icon
  return (
    <div className="flex h-full flex-col">
      <div className="border-b border-gray-200 px-4 pb-0 pt-3 dark:border-gray-800">
        <div className="mb-2 flex items-center gap-2">
          <span className="grid h-7 w-7 place-items-center rounded-md bg-brand-500 text-white"><Icon className="h-4 w-4" /></span>
          <input value={c.title} onChange={e => set({ title: e.target.value }, 'title')} placeholder={info.label} aria-label="Title"
            className="min-w-0 flex-1 border-0 bg-transparent p-0 text-sm font-semibold focus:ring-0" />
          <button type="button" aria-label="Close" onClick={() => dispatch({ type: 'select', id: null })} className="rounded p-1 text-gray-400 hover:bg-gray-100 dark:hover:bg-gray-800"><X className="h-4 w-4" /></button>
        </div>
        <div role="tablist" className="flex gap-0.5">
          {tabs.map(t => (
            <button key={t.id} type="button" role="tab" aria-selected={current === t.id} onClick={() => setTab(t.id)}
              className={`-mb-px border-b-2 px-2.5 py-2 text-xs font-medium transition ${current === t.id ? 'border-brand-500 text-brand-700 dark:text-brand-300' : 'border-transparent text-gray-500 hover:text-gray-800'}`}>{t.label}</button>
          ))}
        </div>
      </div>
      <div className="min-h-0 flex-1 overflow-y-auto" key={`${c.id}:${current}`}>
        <div className="animate-fade-in">
          {current === 'data' && <DataTab c={c} set={set} />}
          {current === 'show' && <ShowTab c={c} def={def} set={set} />}
          {current === 'look' && <LookTab c={c} set={set} />}
          {current === 'buttons' && <ButtonsTab c={c} set={set} />}
          {current === 'more' && <MoreTab c={c} def={def} dispatch={dispatch} set={set} />}
        </div>
      </div>
    </div>
  )
}

type Setter = (patch: Partial<Component>, key?: string) => void

// ── Data ─────────────────────────────────────────────────────────────────────

const SOURCE_KINDS: { kind: SourceKind; label: string; icon: typeof Plug; about: string }[] = [
  { kind: 'mcp', label: 'A connector', icon: Plug, about: 'Read from one of your MCP connectors, such as Kite or Jira' },
  { kind: 'api', label: 'An API', icon: Webhook, about: 'Read from an API connector you set up' },
  { kind: 'records', label: 'A list Jizza keeps', icon: Database, about: 'Rows Jizza stores for you' },
  { kind: 'sample', label: 'Sample rows', icon: FlaskConical, about: 'Typed-in rows, to try a design' },
]

function DataTab({ c, set }: { c: Component; set: Setter }) {
  const sources = useQuery({ queryKey: moduleKeys.sources, queryFn: modulesApi.sources, staleTime: 60_000 })
  const s: Source = c.source ?? { kind: 'none' }
  const setSource = (patch: Partial<Source>, key?: string) => set({ source: { ...s, ...patch } }, key ? `source.${key}` : undefined)
  const { fields, preview } = useFieldsOf(c)
  return (
    <>
      <Section title="Where the rows come from">
        <div className="grid grid-cols-2 gap-1.5">
          {SOURCE_KINDS.map(k => {
            const Icon = k.icon
            return (
              <button key={k.kind} type="button" title={k.about} aria-pressed={s.kind === k.kind}
                onClick={() => set({ source: k.kind === 'sample' ? { kind: 'sample', rows: s.rows ?? SAMPLE } : { kind: k.kind } })}
                className={`flex items-center gap-2 rounded-lg border px-2.5 py-2 text-left text-xs transition ${s.kind === k.kind ? 'border-brand-500 bg-brand-50 text-brand-800 dark:bg-brand-900/30 dark:text-brand-100' : 'border-gray-200 hover:border-gray-300 dark:border-gray-700'}`}>
                <Icon className="h-4 w-4 shrink-0" />{k.label}
              </button>
            )
          })}
        </div>
        {s.kind === 'mcp' && <McpPicker s={s} sources={sources.data} setSource={setSource} />}
        {s.kind === 'api' && (
          <Labelled label="Action">
            <select className={inputCls} value={s.actionId ?? ''} onChange={e => {
              const svc = sources.data?.api.find(x => x.actions.some(a => a.actionId === e.target.value))
              setSource({ actionId: e.target.value || undefined, serviceId: svc?.serviceId })
            }}>
              <option value="">Choose…</option>
              {sources.data?.api.map(svc => (
                <optgroup key={svc.serviceId} label={svc.name}>
                  {svc.actions.map(a => <option key={a.actionId} value={a.actionId} disabled={!a.reads}>{a.label}{a.reads ? '' : ' (changes things: use as a button)'}</option>)}
                </optgroup>
              ))}
            </select>
          </Labelled>
        )}
        {s.kind === 'records' && (
          <Labelled label="List" hint="Make and fill lists under Pages > Lists Jizza keeps.">
            <select className={inputCls} value={s.recordTypeId ?? ''} onChange={e => setSource({ recordTypeId: e.target.value || undefined })}>
              <option value="">Choose…</option>
              {sources.data?.recordTypes.map(t => <option key={t.id} value={t.id}>{t.name} ({t.rows} rows)</option>)}
            </select>
          </Labelled>
        )}
        {s.kind === 'sample' && <SampleRows s={s} setSource={setSource} />}
      </Section>
      {(s.kind === 'mcp' || s.kind === 'api') && (
        <Section title="Inputs the tool gets">
          <ArgsEditor args={s.args ?? {}} schema={s.kind === 'mcp' ? sources.data?.mcp.find(x => x.serverId === s.serverId)?.tools.find(t => t.name === s.tool)?.inputSchema : undefined}
            onChange={args => setSource({ args }, 'args')} />
          <p className="text-[11px] text-gray-400">Use {'{{ filter.field }}'} to pass a page filter.</p>
        </Section>
      )}
      {s.kind !== 'none' && s.kind !== 'sample' && (
        <Section title="What came back" action={
          <button type="button" onClick={() => void preview.refetch()} className="inline-flex items-center gap-1 text-xs text-brand-600 hover:underline">
            <RefreshCw className={`h-3 w-3 ${preview.isFetching ? 'animate-spin' : ''}`} />Try it
          </button>}>
          {preview.isFetching && !preview.data ? <div className="h-10 animate-pulse rounded bg-gray-100 dark:bg-gray-800" />
            : preview.error ? <p className="rounded-lg bg-red-50 px-2 py-1.5 text-xs text-red-700 dark:bg-red-950/40 dark:text-red-300">{preview.error instanceof ApiError ? preview.error.message : preview.error.message}</p>
              : preview.data ? (
                <div className="space-y-2 text-xs">
                  <p className="text-gray-600 dark:text-gray-300"><b>{preview.data.rows.length}{preview.data.truncated ? '+' : ''}</b> rows, <b>{fields.length}</b> fields</p>
                  {preview.data.lists.length > 1 && (
                    <Labelled label="Which list" hint="The answer holds more than one list.">
                      <select className={inputCls} value={s.path ?? preview.data.path} onChange={e => setSource({ path: e.target.value })}>
                        {preview.data.lists.map(l => <option key={l.path} value={l.path}>{l.path || 'The whole answer'} ({l.count})</option>)}
                      </select>
                    </Labelled>
                  )}
                  {c.fields.length === 0 && fields.length > 0 && (
                    <button type="button" onClick={() => set({ fields: fields.slice(0, c.kind === 'table' ? 6 : 4).map(f => ({ field: f.name, label: f.label, format: f.format })) })}
                      className="inline-flex items-center gap-1 rounded-lg bg-brand-500 px-2.5 py-1.5 font-medium text-white hover:bg-brand-600">
                      <Sparkles className="h-3.5 w-3.5" />Show the first {Math.min(fields.length, c.kind === 'table' ? 6 : 4)} fields
                    </button>
                  )}
                </div>
              ) : <p className="text-xs text-gray-400">Pick a tool to see what it returns.</p>}
        </Section>
      )}
      {s.kind !== 'none' && s.kind !== 'sample' && s.kind !== 'records' && (
        <Section title="Freshness">
          <Labelled label={`Fetch again after ${fmtSeconds(s.refreshSeconds ?? 60)}`}>
            <input type="range" min={0} max={7} step={1} value={REFRESH.indexOf(nearest(s.refreshSeconds ?? 60))}
              onChange={e => setSource({ refreshSeconds: REFRESH[Number(e.target.value)] }, 'refresh')} className="w-full accent-brand-500" />
          </Labelled>
        </Section>
      )}
    </>
  )
}

const REFRESH = [0, 15, 60, 300, 900, 3600, 21600, 86400]
const nearest = (n: number) => REFRESH.reduce((a, b) => (Math.abs(b - n) < Math.abs(a - n) ? b : a))
const fmtSeconds = (n: number) => (n === 0 ? 'every time' : n < 60 ? `${n} seconds` : n < 3600 ? `${n / 60} minute${n === 60 ? '' : 's'}` : n < 86400 ? `${n / 3600} hour${n === 3600 ? '' : 's'}` : 'a day')

const SAMPLE = [
  { name: 'Infosys', sector: 'IT', qty: 40, price: 1520.5, changePercent: 1.2 },
  { name: 'HDFC Bank', sector: 'Banks', qty: 25, price: 1610, changePercent: -0.6 },
  { name: 'TCS', sector: 'IT', qty: 10, price: 3810, changePercent: 0.4 },
  { name: 'ITC', sector: 'FMCG', qty: 120, price: 432.2, changePercent: -1.1 },
]

function McpPicker({ s, sources, setSource }: { s: Source; sources: Sources | undefined; setSource: (p: Partial<Source>) => void }) {
  const servers = sources?.mcp ?? []
  const server = servers.find(x => x.serverId === s.serverId)
  if (!servers.length) return <p className="rounded-lg bg-gray-50 px-3 py-2 text-xs text-gray-500 dark:bg-gray-800/60">No connectors yet. Add one under Settings &gt; Connectors.</p>
  return (
    <>
      <Labelled label="Connector">
        <select className={inputCls} value={s.serverId ?? ''} onChange={e => setSource({ serverId: e.target.value || undefined, tool: undefined, path: undefined })}>
          <option value="">Choose…</option>
          {servers.map(x => <option key={x.serverId} value={x.serverId}>{x.name}{x.ready ? '' : ' (sign in first)'}</option>)}
        </select>
      </Labelled>
      {server && (
        <Labelled label="Tool" hint="Only tools that just read can fill a part. Tools that change things go on buttons.">
          <div className="max-h-56 space-y-1 overflow-y-auto">
            {server.tools.map(t => (
              <button key={t.name} type="button" disabled={!t.reads} onClick={() => setSource({ tool: t.name, path: undefined })}
                className={`flex w-full items-start gap-2 rounded-lg border px-2.5 py-1.5 text-left text-xs transition disabled:cursor-not-allowed disabled:opacity-40 ${s.tool === t.name ? 'border-brand-500 bg-brand-50 dark:bg-brand-900/30' : 'border-gray-200 hover:border-gray-300 dark:border-gray-700'}`}>
                {!t.reads && <Lock className="mt-0.5 h-3 w-3 shrink-0" />}
                <span className="min-w-0"><span className="block font-medium">{t.label}</span>{t.description && <span className="line-clamp-2 text-gray-500">{t.description}</span>}</span>
              </button>
            ))}
          </div>
        </Labelled>
      )}
    </>
  )
}

function SampleRows({ s, setSource }: { s: Source; setSource: (p: Partial<Source>, key?: string) => void }) {
  const [text, setText] = useState(() => JSON.stringify(s.rows ?? [], null, 1))
  const [bad, setBad] = useState(false)
  return (
    <Labelled label="Rows (JSON)" hint="Good for trying a design. Switch to a real tool before you publish.">
      <textarea value={text} rows={8} spellCheck={false} onChange={e => {
        setText(e.target.value)
        try {
          const v = JSON.parse(e.target.value)
          if (Array.isArray(v)) { setSource({ rows: v }, 'rows'); setBad(false) } else setBad(true)
        } catch { setBad(true) }
      }} className={`${inputCls} font-mono text-[11px] ${bad ? 'border-red-400' : ''}`} />
    </Labelled>
  )
}

function ArgsEditor({ args, schema, onChange }: { args: Record<string, unknown>; schema?: unknown; onChange: (a: Record<string, unknown>) => void }) {
  const props = Object.keys(((schema as { properties?: Record<string, unknown> })?.properties) ?? {})
  const keys = [...new Set([...props, ...Object.keys(args)])]
  const [extra, setExtra] = useState('')
  return (
    <div className="space-y-1.5">
      {keys.map(k => (
        <div key={k} className="flex items-center gap-2">
          <span className="w-24 shrink-0 truncate text-xs text-gray-500" title={k}>{labelOf(k)}</span>
          <input value={String(args[k] ?? '')} placeholder="leave empty" onChange={e => {
            const next = { ...args }
            if (e.target.value === '') delete next[k]
            else next[k] = e.target.value
            onChange(next)
          }} className={`${inputCls} py-1 text-xs`} />
        </div>
      ))}
      <form className="flex gap-1.5" onSubmit={e => { e.preventDefault(); if (extra.trim()) { onChange({ ...args, [extra.trim()]: '' }); setExtra('') } }}>
        <input value={extra} onChange={e => setExtra(e.target.value)} placeholder="Another input" className={`${inputCls} py-1 text-xs`} />
        <button type="submit" className="rounded-lg bg-gray-100 px-2 text-xs dark:bg-gray-800"><Plus className="h-3.5 w-3.5" /></button>
      </form>
    </div>
  )
}

// ── Show: fields and what each part needs ───────────────────────────────────

function ShowTab({ c, def, set }: { c: Component; def: PageDef; set: Setter }) {
  const { fields: available } = useFieldsOf(c)
  const opts = c.options ?? {}
  const setOpt = (patch: Record<string, unknown>, key?: string) => set({ options: { ...opts, ...patch } }, key ? `opt.${key}` : undefined)
  const numeric = available.filter(f => ['number', 'money', 'percent'].includes(f.format))
  return (
    <>
      {c.kind === 'stat' && (
        <Section title="The number">
          <Seg label="Measure" value={String(opts.measure ?? 'count')} onChange={v => setOpt({ measure: v })}
            options={[{ value: 'count', label: 'Count' }, { value: 'sum', label: 'Total' }, { value: 'avg', label: 'Average' }, { value: 'max', label: 'Highest' }, { value: 'min', label: 'Lowest' }]} />
          {!!opts.measure && opts.measure !== 'count' && <FieldSelect label="Of" value={opts.valueField as string} fields={numeric.length ? numeric : available} onChange={v => setOpt({ valueField: v })} empty="Choose…" />}
          <Labelled label="Shown as"><Seg label="Format" value={String(opts.format ?? 'number')} onChange={v => setOpt({ format: v })} options={[{ value: 'number', label: '1,234' }, { value: 'money', label: '₹' }, { value: 'percent', label: '%' }]} /></Labelled>
          <Labelled label="Target (for a ring or meter)"><input type="number" className={inputCls} value={String(opts.target ?? '')} onChange={e => setOpt({ target: e.target.value === '' ? undefined : Number(e.target.value) }, 'target')} /></Labelled>
          <Labelled label="Words under it"><input className={inputCls} value={String(opts.caption ?? '')} onChange={e => setOpt({ caption: e.target.value }, 'caption')} placeholder="holdings" /></Labelled>
        </Section>
      )}
      {c.kind === 'chart' && (
        <Section title="The chart">
          <FieldSelect label="One bar (or point) per" value={opts.xField as string} fields={available} onChange={v => setOpt({ xField: v })} empty="Choose…" />
          <Seg label="Measure" value={String(opts.measure ?? 'count')} onChange={v => setOpt({ measure: v })}
            options={[{ value: 'count', label: 'Count' }, { value: 'sum', label: 'Total' }, { value: 'avg', label: 'Average' }, { value: 'max', label: 'Highest' }]} />
          {!!opts.measure && opts.measure !== 'count' && <FieldSelect label="Of" value={opts.valueField as string} fields={numeric.length ? numeric : available} onChange={v => setOpt({ valueField: v })} empty="Choose…" />}
          <Labelled label="Shown as"><Seg label="Format" value={String(opts.format ?? 'number')} onChange={v => setOpt({ format: v })} options={[{ value: 'number', label: '1,234' }, { value: 'money', label: '₹' }, { value: 'percent', label: '%' }]} /></Labelled>
          <Toggle checked={opts.clickToFilter !== false} onChange={v => setOpt({ clickToFilter: v })} label="Clicking a part filters the page" hint="Every other part narrows to what was clicked." />
        </Section>
      )}
      {c.kind === 'kanban' && (
        <Section title="The board">
          <FieldSelect label="Columns by" value={opts.statusField as string} fields={available} onChange={v => setOpt({ statusField: v })} empty="Choose…" />
          <Labelled label="Column order (optional)" hint="Comma separated, such as To do, Doing, Done.">
            <input className={inputCls} value={Array.isArray(opts.columns) ? (opts.columns as string[]).join(', ') : ''} onChange={e => setOpt({ columns: e.target.value ? e.target.value.split(',').map(x => x.trim()).filter(Boolean) : undefined }, 'columns')} />
          </Labelled>
          <FieldSelect label="Dragging a card runs" value={opts.moveActionId as string} fields={c.actions.map(a => ({ name: a.id, label: a.label }))} onChange={v => setOpt({ moveActionId: v })} empty="Nothing (cards stay put)"
            hint="Make a row button whose input uses {{ form.to }} for the new column." />
        </Section>
      )}
      {c.kind === 'calendar' && <Section title="The calendar"><FieldSelect label="Date" value={opts.dateField as string} fields={available} onChange={v => setOpt({ dateField: v })} empty="Choose…" /></Section>}
      {c.kind === 'tree' && (
        <Section title="The tree">
          <FieldSelect label="Each row's id" value={opts.idField as string} fields={available} onChange={v => setOpt({ idField: v })} empty="id" />
          <FieldSelect label="Its parent's id" value={opts.parentField as string} fields={available} onChange={v => setOpt({ parentField: v })} empty="parentId" />
        </Section>
      )}
      {(c.kind === 'detail' || c.kind === 'keyvalue') && (
        <Section title="Which row">
          <FieldSelect label="Follow the row picked in" value={opts.follow as string}
            fields={def.components.filter(x => ['table', 'cards', 'list', 'kanban', 'calendar', 'tree'].includes(x.kind)).map(x => ({ name: x.id, label: x.title || KIND[x.kind].label }))}
            onChange={v => setOpt({ follow: v })} empty="Its own rows (step through them)" />
        </Section>
      )}
      {c.kind === 'alert' && (
        <Section title="When it shows">
          <FieldSelect label="When" value={opts.whenField as string} fields={available} onChange={v => setOpt({ whenField: v, whenOp: v ? opts.whenOp ?? 'lt' : 'any' })} empty="There are any rows" />
          {!!opts.whenField && (
            <div className="flex gap-2">
              <select className={inputCls} value={String(opts.whenOp ?? 'lt')} onChange={e => setOpt({ whenOp: e.target.value })}>
                <option value="lt">is below</option><option value="gt">is above</option><option value="eq">is</option><option value="ne">is not</option><option value="contains">contains</option><option value="empty">is empty</option>
              </select>
              {opts.whenOp !== 'empty' && <input className={inputCls} value={String(opts.whenValue ?? '')} onChange={e => setOpt({ whenValue: e.target.value }, 'whenValue')} placeholder="10" />}
            </div>
          )}
          <Labelled label="Message" hint="{{count}} becomes how many rows match."><input className={inputCls} value={String(opts.body ?? '')} onChange={e => setOpt({ body: e.target.value }, 'body')} /></Labelled>
        </Section>
      )}
      {c.kind === 'text' && (
        <Section title="Words">
          <textarea rows={6} className={inputCls} value={String(opts.body ?? '')} onChange={e => setOpt({ body: e.target.value }, 'body')} />
          <p className="text-[11px] text-gray-400">**Bold** works. A blank line starts a new paragraph.</p>
        </Section>
      )}
      {c.kind !== 'text' && (
        <FieldsEditor c={c} available={available} set={set} />
      )}
    </>
  )
}

/** Pick which fields show, in what order, under what name and how. */
function FieldsEditor({ c, available, set }: { c: Component; available: { name: string; label: string; format: Format }[]; set: Setter }) {
  const [drag, setDrag] = useState<number | null>(null)
  const [open, setOpen] = useState<string | null>(null)
  const chosen = c.fields
  const unused = available.filter(a => !chosen.some(f => f.field === a.name))
  const update = (i: number, patch: Partial<FieldRef>, key?: string) => set({ fields: chosen.map((f, j) => (j === i ? { ...f, ...patch } : f)) }, key ? `field.${i}.${key}` : undefined)
  const slots = SLOTS[c.kind]
  const isForm = c.kind === 'form'
  const required = new Set((c.options?.required as string[] | undefined) ?? [])
  const choices = (c.options?.choices ?? {}) as Record<string, string[]>
  const [newQ, setNewQ] = useState('')
  return (
    <Section title={isForm ? 'Questions' : c.kind === 'filterbar' ? 'Filter by' : 'Fields shown'} action={<span className="text-[11px] text-gray-400">drag to reorder</span>}>
      <ul className="space-y-1">
        {chosen.map((f, i) => (
          <li key={f.field} draggable onDragStart={() => setDrag(i)} onDragEnd={() => setDrag(null)}
            onDragOver={e => {
              e.preventDefault()
              if (drag == null || drag === i) return
              const next = [...chosen]
              const [x] = next.splice(drag, 1)
              next.splice(i, 0, x)
              set({ fields: next })
              setDrag(i)
            }}
            className={`rounded-lg border border-gray-200 bg-white transition dark:border-gray-700 dark:bg-gray-900 ${drag === i ? 'opacity-40' : ''}`}>
            <div className="flex items-center gap-1.5 px-2 py-1.5">
              <GripVertical className="h-3.5 w-3.5 shrink-0 cursor-grab text-gray-300" />
              <button type="button" onClick={() => setOpen(o => (o === f.field ? null : f.field))} className="min-w-0 flex-1 truncate text-left text-sm">
                {f.label}{f.slot && <span className="ml-1 rounded bg-brand-50 px-1 text-[10px] text-brand-700 dark:bg-brand-900/30 dark:text-brand-200">{f.slot}</span>}
              </button>
              <span className="text-[10px] text-gray-400">{FORMATS.find(x => x.value === f.format)?.label}</span>
              <button type="button" aria-label={f.hidden ? 'Show' : 'Hide'} title={f.hidden ? 'Hidden (still sent to buttons)' : 'Hide'} onClick={() => update(i, { hidden: !f.hidden })} className="rounded p-0.5 text-gray-400 hover:text-gray-700">
                {f.hidden ? <EyeOff className="h-3.5 w-3.5" /> : <Eye className="h-3.5 w-3.5" />}
              </button>
              <button type="button" aria-label="Remove" onClick={() => set({ fields: chosen.filter((_, j) => j !== i) })} className="rounded p-0.5 text-gray-400 hover:text-red-600"><X className="h-3.5 w-3.5" /></button>
            </div>
            {open === f.field && (
              <div className="space-y-2 border-t border-gray-100 px-2.5 py-2 animate-fade-in dark:border-gray-800">
                <Labelled label="Name people see"><input className={inputCls} value={f.label} onChange={e => update(i, { label: e.target.value }, 'label')} /></Labelled>
                <Labelled label={isForm ? 'Answer type' : 'Shown as'}>
                  <select className={inputCls} value={f.format} onChange={e => update(i, { format: e.target.value as Format })}>
                    {FORMATS.map(x => <option key={x.value} value={x.value}>{x.label}</option>)}
                  </select>
                </Labelled>
                {f.format === 'money' && <Labelled label="Currency"><input className={inputCls} maxLength={3} value={f.currency ?? 'INR'} onChange={e => update(i, { currency: e.target.value.toUpperCase() }, 'currency')} /></Labelled>}
                {slots && (
                  <Labelled label="Place on the card">
                    <select className={inputCls} value={f.slot ?? ''} onChange={e => update(i, { slot: e.target.value || undefined })}>
                      <option value="">In order</option>{slots.map(s => <option key={s} value={s}>{labelOf(s)}</option>)}
                    </select>
                  </Labelled>
                )}
                {isForm && (
                  <>
                    <Toggle checked={required.has(f.field)} label="Must be answered" onChange={v => {
                      const r = new Set(required); if (v) r.add(f.field); else r.delete(f.field)
                      set({ options: { ...(c.options ?? {}), required: [...r] } })
                    }} />
                    <Labelled label="Choices (optional)" hint="Comma separated; up to 5 show as chips.">
                      <input className={inputCls} value={(choices[f.field] ?? []).join(', ')} onChange={e => set({ options: { ...(c.options ?? {}), choices: { ...choices, [f.field]: e.target.value.split(',').map(x => x.trim()).filter(Boolean) } } }, `choices.${f.field}`)} />
                    </Labelled>
                  </>
                )}
              </div>
            )}
          </li>
        ))}
      </ul>
      {unused.length > 0 && (
        <div className="flex flex-wrap gap-1">
          {unused.map(a => (
            <button key={a.name} type="button" onClick={() => set({ fields: [...chosen, { field: a.name, label: a.label, format: a.format }] })}
              className="inline-flex items-center gap-1 rounded-full border border-dashed border-gray-300 px-2 py-0.5 text-xs text-gray-600 transition hover:border-brand-400 hover:bg-brand-50 hover:text-brand-700 dark:border-gray-600 dark:text-gray-300 dark:hover:bg-brand-900/20">
              <Plus className="h-3 w-3" />{a.label}
            </button>
          ))}
        </div>
      )}
      {isForm && (
        <form className="flex gap-1.5" onSubmit={e => {
          e.preventDefault()
          const label = newQ.trim()
          if (!label) return
          const field = label.toLowerCase().replace(/[^a-z0-9]+(.)/g, (_, ch: string) => ch.toUpperCase()).replace(/[^a-zA-Z0-9]/g, '') || `q${chosen.length + 1}`
          set({ fields: [...chosen, { field, label, format: 'text' }] })
          setNewQ('')
        }}>
          <input value={newQ} onChange={e => setNewQ(e.target.value)} placeholder="Add a question" className={`${inputCls} text-xs`} />
          <button type="submit" className="rounded-lg bg-brand-500 px-2 text-white"><Plus className="h-4 w-4" /></button>
        </form>
      )}
      {!available.length && !isForm && <p className="text-xs text-gray-400">Pick the data first; its fields show here.</p>}
    </Section>
  )
}

// ── Look ─────────────────────────────────────────────────────────────────────

const WIDTHS = [{ value: 3, label: '¼' }, { value: 4, label: '⅓' }, { value: 6, label: '½' }, { value: 8, label: '⅔' }, { value: 12, label: 'Full' }]
const ROW_VIEWS = ['table', 'cards', 'list', 'kanban', 'calendar']

function LookTab({ c, set }: { c: Component; set: Setter }) {
  const info = KIND[c.kind]
  const h: Helpers = c.helpers ?? {}
  const setH = (patch: Partial<Helpers>) => set({ helpers: { ...h, ...patch } })
  const { fields } = useFieldsOf(c)
  const isRows = ['table', 'cards', 'list', 'kanban', 'calendar', 'tree'].includes(c.kind)
  return (
    <>
      <Section title="Design">
        <div className="grid grid-cols-2 gap-1.5">
          {Object.entries(info.variants).map(([v, label]) => (
            <button key={v} type="button" aria-pressed={c.variant === v} onClick={() => set({ variant: v })}
              className={`group rounded-lg border p-2 text-left text-xs transition hover:-translate-y-0.5 ${c.variant === v ? 'border-brand-500 bg-brand-50 font-medium text-brand-800 ring-2 ring-brand-500/20 dark:bg-brand-900/30 dark:text-brand-100' : 'border-gray-200 hover:border-gray-300 dark:border-gray-700'}`}>
              <VariantThumb kind={c.kind} variant={v} />
              {label}
            </button>
          ))}
        </div>
      </Section>
      <Section title="Size">
        <Seg label="Width" value={WIDTHS.some(w => w.value === c.width) ? c.width : -1} onChange={v => v > 0 && set({ width: v })}
          options={WIDTHS.map(w => ({ value: w.value, label: w.label }))} />
        <input type="range" min={1} max={12} value={c.width} onChange={e => set({ width: Number(e.target.value) }, 'width')} className="w-full accent-brand-500" aria-label="Width in twelfths" />
      </Section>
      <Section title="Words">
        <Labelled label="Line under the title"><input className={inputCls} value={c.description ?? ''} onChange={e => set({ description: e.target.value || undefined }, 'description')} /></Labelled>
      </Section>
      {isRows && (
        <Section title="Tools for people using it">
          <Toggle checked={!!h.search} onChange={v => setH({ search: v })} label="Search box" />
          <Labelled label="Filter chips" hint="People narrow the rows by these fields.">
            <div className="flex flex-wrap gap-1">
              {fields.map(f => {
                const on = (h.filters ?? []).includes(f.name)
                return (
                  <button key={f.name} type="button" aria-pressed={on} onClick={() => setH({ filters: on ? (h.filters ?? []).filter(x => x !== f.name) : [...(h.filters ?? []), f.name] })}
                    className={`rounded-full border px-2 py-0.5 text-xs transition ${on ? 'border-brand-500 bg-brand-500 text-white' : 'border-gray-200 text-gray-600 hover:border-gray-300 dark:border-gray-700 dark:text-gray-300'}`}>{f.label}</button>
                )
              })}
            </div>
          </Labelled>
          <FieldSelect label="Group by at first" value={h.groupBy ?? undefined} fields={fields} onChange={v => setH({ groupBy: v ?? null })} empty="No groups" />
          <div className="flex items-end gap-2">
            <div className="flex-1"><FieldSelect label="Sort by at first" value={h.sort?.field ?? undefined} fields={fields} onChange={v => setH({ sort: { field: v ?? null, dir: h.sort?.dir ?? 'asc' } })} empty="As they come" /></div>
            {h.sort?.field && <Seg label="Order" value={h.sort.dir} onChange={v => setH({ sort: { field: h.sort!.field, dir: v } })} options={[{ value: 'asc', label: 'A→Z' }, { value: 'desc', label: 'Z→A' }]} />}
          </div>
          <Labelled label="Designs people can switch to">
            <div className="flex flex-wrap gap-1">
              {ROW_VIEWS.map(v => {
                const on = (h.views ?? [c.kind]).includes(v) || v === c.kind
                return (
                  <button key={v} type="button" aria-pressed={on} disabled={v === c.kind}
                    onClick={() => { const cur = new Set(h.views ?? [c.kind]); cur.add(c.kind); if (cur.has(v)) cur.delete(v); else cur.add(v); setH({ views: ROW_VIEWS.filter(x => cur.has(x)) }) }}
                    className={`rounded-full border px-2 py-0.5 text-xs transition disabled:opacity-70 ${on ? 'border-brand-500 bg-brand-50 text-brand-700 dark:bg-brand-900/30 dark:text-brand-200' : 'border-gray-200 text-gray-600 dark:border-gray-700 dark:text-gray-300'}`}>{KIND[v as keyof typeof KIND]?.label}</button>
                )
              })}
            </div>
          </Labelled>
          <Labelled label={`Rows at a time: ${h.pageSize ?? 50}`}><input type="range" min={10} max={200} step={10} value={h.pageSize ?? 50} onChange={e => setH({ pageSize: Number(e.target.value) })} className="w-full accent-brand-500" /></Labelled>
        </Section>
      )}
    </>
  )
}

/** A small drawing of each design so the choice is visual. */
function VariantThumb({ kind, variant }: { kind: string; variant: string }) {
  const bar = 'rounded-sm bg-gray-300 dark:bg-gray-600'
  const acc = 'rounded-sm bg-brand-400'
  const box = 'mb-1.5 grid h-10 gap-0.5 overflow-hidden rounded-md bg-gray-50 p-1 dark:bg-gray-800'
  if (kind === 'chart') {
    if (variant === 'donut') return <div className={`${box} place-items-center`}><span className="h-7 w-7 rounded-full border-[5px] border-brand-400 border-r-sky-300 border-t-emerald-300" /></div>
    if (variant === 'line' || variant === 'area') return <div className={box}><svg viewBox="0 0 40 16" className="h-full w-full"><path d="M0,14 L10,8 L20,10 L30,3 L40,6" fill={variant === 'area' ? 'rgb(167 139 250 / .4)' : 'none'} stroke="rgb(124 58 237)" strokeWidth="1.5" /></svg></div>
    if (variant === 'hbar') return <div className={box}>{[90, 60, 35].map(w => <span key={w} className={acc} style={{ width: `${w}%`, height: 6 }} />)}</div>
    return <div className={`${box} grid-cols-5 items-end`}>{[40, 80, 55, 95, 30].map((h, i) => <span key={i} className={acc} style={{ height: `${h}%` }} />)}</div>
  }
  if (kind === 'cards') return <div className={`${box} grid-cols-3`}>{[0, 1, 2].map(i => <span key={i} className="rounded-sm bg-white ring-1 ring-gray-200 dark:bg-gray-900 dark:ring-gray-700">{variant === 'media' && <span className="block h-2 bg-sky-200" />}{variant === 'stat' && <span className="m-0.5 block h-2 w-3/4 rounded-sm bg-brand-400" />}</span>)}</div>
  if (kind === 'table') return <div className={box}>{[0, 1, 2, 3].map(i => <span key={i} className={`h-1.5 ${variant === 'striped' && i % 2 ? 'bg-gray-200 dark:bg-gray-700' : bar} ${variant === 'comfortable' ? 'my-0.5' : ''}`} />)}</div>
  if (kind === 'stat') return <div className={`${box} place-items-center`}>{variant === 'ring' ? <span className="h-7 w-7 rounded-full border-4 border-brand-400 border-r-gray-200" /> : variant === 'meter' ? <span className="h-2 w-3/4 rounded-full bg-gradient-to-r from-brand-400 from-60% to-gray-200 to-60%" /> : <span className="text-sm font-bold text-brand-500">42</span>}</div>
  return <div className={box}>{[0, 1, 2].map(i => <span key={i} className={`h-2 ${i === 0 ? acc : bar}`} style={{ width: `${90 - i * 20}%` }} />)}</div>
}

// ── Buttons ──────────────────────────────────────────────────────────────────

const PLACES: { value: ActionPlace; label: string }[] = [
  { value: 'row', label: 'On each row' }, { value: 'header', label: 'Above the rows' }, { value: 'bulk', label: 'On picked rows' },
  { value: 'submit', label: 'Sends the form' }, { value: 'button', label: 'On its own' },
]

const TARGETS: { kind: TargetKind; label: string; icon: typeof Plug }[] = [
  { kind: 'mcp', label: 'A connector tool', icon: Plug },
  { kind: 'api', label: 'An API action', icon: Webhook },
  { kind: 'workflow', label: 'A workflow', icon: Workflow },
  { kind: 'record', label: 'A Jizza list', icon: Database },
]

function ButtonsTab({ c, set }: { c: Component; set: Setter }) {
  const [open, setOpen] = useState<string | null>(c.actions[0]?.id ?? null)
  const place: ActionPlace = c.kind === 'form' ? 'submit' : c.kind === 'button' ? 'button' : ['table', 'cards', 'list', 'kanban', 'calendar', 'tree', 'detail', 'keyvalue'].includes(c.kind) ? 'row' : 'button'
  const add = () => {
    const ids = new Set(c.actions.map(a => a.id))
    let n = c.actions.length + 1
    while (ids.has(`act${n}`)) n++
    const a: Action = { id: `act${n}`, label: 'Do it', on: place, style: 'primary', confirm: true, target: { kind: 'none' }, inputs: {}, after: ['toast', 'refresh'] }
    set({ actions: [...c.actions, a] })
    setOpen(a.id)
  }
  return (
    <>
      <Section title="Buttons" action={<button type="button" onClick={add} className="inline-flex items-center gap-1 text-xs font-medium text-brand-600 hover:underline"><Plus className="h-3.5 w-3.5" />Add a button</button>}>
        {!c.actions.length && (
          <p className="text-xs text-gray-500">A button sends this part's data to another tool: sell a holding, mark a lead won, start a workflow. Jizza asks people to confirm before anything changes.</p>
        )}
        <ul className="space-y-2">
          {c.actions.map((a, i) => (
            <li key={a.id} className="rounded-lg border border-gray-200 dark:border-gray-700">
              <button type="button" onClick={() => setOpen(o => (o === a.id ? null : a.id))} className="flex w-full items-center gap-2 px-2.5 py-2 text-left">
                <span className={`rounded px-2 py-0.5 text-xs font-medium ${a.style === 'danger' ? 'bg-red-100 text-red-700' : a.style === 'secondary' ? 'bg-gray-100 text-gray-700 dark:bg-gray-800 dark:text-gray-200' : 'bg-brand-500 text-white'}`}>{a.label}</span>
                <span className="flex-1 truncate text-[11px] text-gray-400">{PLACES.find(p => p.value === a.on)?.label} · {a.target.kind === 'none' ? 'does nothing yet' : TARGETS.find(t => t.kind === a.target.kind)?.label}</span>
              </button>
              {open === a.id && (
                <ActionEditor c={c} a={a} onChange={(patch, key) => set({ actions: c.actions.map((x, j) => (j === i ? { ...x, ...patch } : x)) }, key ? `act.${a.id}.${key}` : undefined)}
                  onRemove={() => set({ actions: c.actions.filter((_, j) => j !== i) })} />
              )}
            </li>
          ))}
        </ul>
      </Section>
    </>
  )
}

function ActionEditor({ c, a, onChange, onRemove }: { c: Component; a: Action; onChange: (p: Partial<Action>, key?: string) => void; onRemove: () => void }) {
  const sources = useQuery({ queryKey: moduleKeys.sources, queryFn: modulesApi.sources, staleTime: 60_000 })
  const { fields } = useFieldsOf(c)
  const t = a.target
  const setT = (patch: Partial<Action['target']>) => onChange({ target: { ...t, ...patch } })
  const server = sources.data?.mcp.find(s => s.serverId === t.serverId)
  const tool = server?.tools.find(x => x.name === t.tool)
  const recordType = sources.data?.recordTypes.find(r => r.id === t.recordTypeId)
  const changes = t.kind === 'mcp' ? !(tool?.reads) : t.kind === 'api' ? !sources.data?.api.flatMap(s => s.actions).find(x => x.actionId === t.actionId)?.reads : t.kind !== 'none'
  const isMoney = tool?.actionType === 'MONEY'
  const schemaKeys = Object.keys(((tool?.inputSchema as { properties?: Record<string, unknown> })?.properties) ?? {})
  const recordFields = useQuery({ queryKey: [...moduleKeys.recordTypes, t.recordTypeId], queryFn: () => recordTypesApi.get(t.recordTypeId!), enabled: t.kind === 'record' && !!t.recordTypeId })
  const inputKeys = [...new Set([...(t.kind === 'mcp' ? schemaKeys : t.kind === 'record' ? (recordFields.data?.fields.map(f => f.name) ?? []) : []), ...Object.keys(a.inputs)])]
  const placeholders = [
    ...(['row', 'bulk'].includes(a.on) || a.on === 'row' ? fields.map(f => ({ value: `{{ row.${f.name} }}`, label: `This row's ${f.label}` })) : []),
    ...(c.kind === 'form' ? c.fields.map(f => ({ value: `{{ form.${f.field} }}`, label: `Answer: ${f.label}` })) : []),
    ...(c.kind === 'kanban' ? [{ value: '{{ form.to }}', label: 'The column it was dropped on' }] : []),
  ]
  const [extra, setExtra] = useState('')
  return (
    <div className="space-y-3 border-t border-gray-100 px-2.5 py-3 animate-fade-in dark:border-gray-800">
      <div className="grid grid-cols-2 gap-2">
        <Labelled label="Label"><input className={inputCls} value={a.label} onChange={e => onChange({ label: e.target.value }, 'label')} /></Labelled>
        <Labelled label="Style">
          <select className={inputCls} value={a.style} onChange={e => onChange({ style: e.target.value as Action['style'] })}>
            <option value="primary">Main</option><option value="secondary">Quiet</option><option value="danger">Careful (red)</option>
          </select>
        </Labelled>
      </div>
      <Labelled label="Where it sits">
        <select className={inputCls} value={a.on} onChange={e => onChange({ on: e.target.value as ActionPlace })}>
          {PLACES.map(p => <option key={p.value} value={p.value}>{p.label}</option>)}
        </select>
      </Labelled>
      <div>
        <span className="mb-1 block text-xs font-medium text-gray-600 dark:text-gray-300">It runs</span>
        <div className="grid grid-cols-2 gap-1.5">
          {TARGETS.map(x => {
            const Icon = x.icon
            return (
              <button key={x.kind} type="button" aria-pressed={t.kind === x.kind} onClick={() => onChange({ target: { kind: x.kind, ...(x.kind === 'record' ? { op: 'create' } : {}) }, inputs: {} })}
                className={`flex items-center gap-1.5 rounded-lg border px-2 py-1.5 text-xs transition ${t.kind === x.kind ? 'border-brand-500 bg-brand-50 text-brand-800 dark:bg-brand-900/30 dark:text-brand-100' : 'border-gray-200 hover:border-gray-300 dark:border-gray-700'}`}>
                <Icon className="h-3.5 w-3.5" />{x.label}
              </button>
            )
          })}
        </div>
      </div>
      {t.kind === 'mcp' && (
        <>
          <select className={inputCls} value={t.serverId ?? ''} onChange={e => setT({ serverId: e.target.value || undefined, tool: undefined })} aria-label="Connector">
            <option value="">Connector…</option>{sources.data?.mcp.map(s => <option key={s.serverId} value={s.serverId}>{s.name}</option>)}
          </select>
          {server && (
            <select className={inputCls} value={t.tool ?? ''} onChange={e => setT({ tool: e.target.value || undefined })} aria-label="Tool">
              <option value="">Tool…</option>{server.tools.map(x => <option key={x.name} value={x.name}>{x.label}{x.actionType && x.actionType !== 'READ' ? ` (${x.actionType.toLowerCase()})` : ''}</option>)}
            </select>
          )}
        </>
      )}
      {t.kind === 'api' && (
        <select className={inputCls} value={t.actionId ?? ''} aria-label="API action" onChange={e => {
          const svc = sources.data?.api.find(x => x.actions.some(y => y.actionId === e.target.value))
          setT({ actionId: e.target.value || undefined, serviceId: svc?.serviceId })
        }}>
          <option value="">Action…</option>
          {sources.data?.api.map(svc => <optgroup key={svc.serviceId} label={svc.name}>{svc.actions.map(x => <option key={x.actionId} value={x.actionId}>{x.label}</option>)}</optgroup>)}
        </select>
      )}
      {t.kind === 'workflow' && (
        <select className={inputCls} value={t.workflowId ?? ''} onChange={e => setT({ workflowId: e.target.value || undefined })} aria-label="Workflow">
          <option value="">Workflow…</option>{sources.data?.workflows.map(w => <option key={w.id} value={w.id}>{w.name}</option>)}
        </select>
      )}
      {t.kind === 'record' && (
        <div className="flex gap-2">
          <select className={inputCls} value={t.op ?? 'create'} onChange={e => setT({ op: e.target.value as 'create' | 'update' | 'delete' })} aria-label="What to do">
            <option value="create">Add a row to</option><option value="update">Change the row in</option><option value="delete">Delete the row from</option>
          </select>
          <select className={inputCls} value={t.recordTypeId ?? ''} onChange={e => setT({ recordTypeId: e.target.value || undefined })} aria-label="List">
            <option value="">List…</option>{sources.data?.recordTypes.map(r => <option key={r.id} value={r.id}>{r.name}</option>)}
          </select>
        </div>
      )}
      {t.kind !== 'none' && !(t.kind === 'record' && t.op === 'delete') && (
        <div>
          <span className="mb-1 block text-xs font-medium text-gray-600 dark:text-gray-300">What it sends{recordType ? ` to ${recordType.name}` : ''}</span>
          <div className="space-y-1.5">
            {inputKeys.map(k => (
              <div key={k} className="flex items-center gap-2">
                <span className="w-24 shrink-0 truncate text-xs text-gray-500" title={k}>{labelOf(k)}</span>
                <ValuePicker value={a.inputs[k] ?? ''} options={placeholders} onChange={(v, remove) => {
                  const next = { ...a.inputs }
                  if (remove) delete next[k]; else next[k] = v
                  onChange({ inputs: next }, `in.${k}`)
                }} />
              </div>
            ))}
            <form className="flex gap-1.5" onSubmit={e => { e.preventDefault(); if (extra.trim()) { onChange({ inputs: { ...a.inputs, [extra.trim()]: '' } }); setExtra('') } }}>
              <input value={extra} onChange={e => setExtra(e.target.value)} placeholder="Another input" className={`${inputCls} py-1 text-xs`} />
              <button type="submit" className="rounded-lg bg-gray-100 px-2 text-xs dark:bg-gray-800"><Plus className="h-3.5 w-3.5" /></button>
            </form>
          </div>
        </div>
      )}
      <div className="rounded-lg bg-gray-50 p-2.5 dark:bg-gray-800/50">
        {changes ? (
          <p className="flex items-start gap-1.5 text-xs text-gray-600 dark:text-gray-300"><Lock className="mt-0.5 h-3.5 w-3.5 shrink-0" />
            {isMoney ? 'This moves money: people always confirm, and may be asked for their password.' : 'This changes something, so people confirm first. Your guardrails still decide.'}</p>
        ) : (
          <Toggle checked={a.confirm} onChange={v => onChange({ confirm: v })} label="Ask before running" />
        )}
        {changes && t.kind === 'record' && <Toggle checked={a.confirm} onChange={v => onChange({ confirm: v })} label="Ask before changing the list" hint="Lists Jizza keeps may skip the question." />}
        <Labelled label="Question in the confirm box"><input className={inputCls} value={a.confirmText ?? ''} placeholder={`${a.label}?`} onChange={e => onChange({ confirmText: e.target.value || undefined }, 'confirmText')} /></Labelled>
        <div className="mt-2"><Labelled label="Message when done"><input className={inputCls} value={a.successMessage ?? ''} placeholder="Done" onChange={e => onChange({ successMessage: e.target.value || undefined }, 'success')} /></Labelled></div>
        <div className="mt-2"><Toggle checked={a.after.includes('refresh')} onChange={v => onChange({ after: v ? [...a.after.filter(x => x !== 'refresh'), 'refresh'] : a.after.filter(x => x !== 'refresh') })} label="Fetch the page again afterwards" /></div>
      </div>
      <button type="button" onClick={onRemove} className="inline-flex items-center gap-1 text-xs text-red-600 hover:underline"><Trash2 className="h-3.5 w-3.5" />Remove this button</button>
    </div>
  )
}

/** A value for one input: a field of the row, an answer, a filter, or typed text. */
function ValuePicker({ value, options, onChange }: { value: string; options: { value: string; label: string }[]; onChange: (v: string, remove?: boolean) => void }) {
  const isRef = options.some(o => o.value === value)
  const [typing, setTyping] = useState(!isRef && value !== '')
  return (
    <div className="flex min-w-0 flex-1 flex-wrap gap-1">
      <select className={`${inputCls} py-1 text-xs ${isRef ? 'font-medium text-brand-700 dark:text-brand-300' : ''}`} value={typing ? '__typed' : isRef ? value : ''}
        onChange={e => {
          if (e.target.value === '__typed') { setTyping(true); onChange('') }
          else { setTyping(false); onChange(e.target.value, e.target.value === '') }
        }}>
        <option value="">Nothing</option>
        {options.map(o => <option key={o.value} value={o.value}>{o.label}</option>)}
        <option value="__typed">Type a value…</option>
      </select>
      {typing && <input className={`${inputCls} basis-full py-1 text-xs`} value={value} autoFocus onChange={e => onChange(e.target.value)} />}
    </div>
  )
}

// ── More ─────────────────────────────────────────────────────────────────────

function MoreTab({ c, def, dispatch, set }: { c: Component; def: PageDef; dispatch: Dispatch<BuilderAction>; set: Setter }) {
  const filterFields = [...new Set([...def.filters.map(f => f.field), ...def.components.flatMap(x => (x.kind === 'chart' && x.options?.xField ? [String(x.options.xField)] : [])), ...def.components.filter(x => x.kind === 'filterbar').flatMap(x => x.fields.map(f => f.field))])]
  const w = c.visibleWhen ?? {}
  return (
    <>
      <Section title="Show only when">
        <FieldSelect label="A page filter is set" value={w.filter ?? w.notEmpty} fields={filterFields.map(f => ({ name: f, label: labelOf(f) }))}
          onChange={v => set({ visibleWhen: v ? { filter: v, equals: w.equals } : undefined })} empty="Always show" hint="Page filters come from filter bars and chart clicks." />
        {w.filter && <Labelled label="…and it is"><input className={inputCls} value={String(w.equals ?? '')} placeholder="any value" onChange={e => set({ visibleWhen: { filter: w.filter, equals: e.target.value || undefined } }, 'equals')} /></Labelled>}
      </Section>
      <Section title="About this part">
        <p className="flex items-center gap-1.5 text-xs text-gray-500"><Bot className="h-3.5 w-3.5" />Jizza knows it as <code className="rounded bg-gray-100 px-1 dark:bg-gray-800">{c.id}</code></p>
        <div className="flex gap-2">
          <button type="button" onClick={() => dispatch({ type: 'duplicate', id: c.id })} className="rounded-lg border border-gray-200 px-3 py-1.5 text-xs hover:bg-gray-50 dark:border-gray-700 dark:hover:bg-gray-800">Duplicate</button>
          <button type="button" onClick={() => dispatch({ type: 'remove', id: c.id })} className="rounded-lg border border-red-200 px-3 py-1.5 text-xs text-red-600 hover:bg-red-50 dark:border-red-900 dark:hover:bg-red-950/40">Remove from page</button>
        </div>
      </Section>
    </>
  )
}
