import { useEffect, useMemo, useRef, useState } from 'react'
import { AlertTriangle, CheckCircle2, ChevronLeft, ChevronRight, Info, X, XCircle } from 'lucide-react'
import type { Component, FieldRef, Format, Row } from '../types'
import { compactNumber, distinct, formatValue, labelOf, measure, narrow, initialView, read, series, shownFields, toNumber, type Measure } from '../logic'
import { seriesColours } from '../theme'
import { usePage, useRows } from './context'
import { Bars, Donut, Line, SideBars } from './Charts'
import { Badge, Value } from './Collection'

function useCountUp(target: number | null, ms = 700): number | null {
  const [v, setV] = useState(target)
  const from = useRef(0)
  useEffect(() => {
    if (target == null) { setV(null); return }
    const start = performance.now()
    const a = from.current
    let raf = 0
    const tick = (t: number) => {
      const p = Math.min(1, (t - start) / ms)
      const e = 1 - Math.pow(1 - p, 3)
      // A whole number (a count) counts in whole steps, so it never shows 3.01 companies.
      const now = a + (target - a) * e
      const shown = p >= 1 ? target : Number.isInteger(target) ? Math.round(now) : now
      from.current = shown
      setV(shown)
      if (p < 1) raf = requestAnimationFrame(tick)
    }
    raf = requestAnimationFrame(tick)
    return () => cancelAnimationFrame(raf)
  }, [target, ms])
  return v
}

function fmt(format: Format | undefined, currency?: string) {
  return (n: number) => {
    if (format === 'money') {
      // Big sums read better short (₹5.2 L) and fit a tile; small ones keep their exact value.
      if (Math.abs(n) >= 1e5) return `${currencySign(currency)}${compactNumber(n)}`
      return formatValue(n, 'money', currency)
    }
    if (format === 'percent') {
      const shown = Math.abs(n) < 10 ? Number(n.toFixed(2)) : Number(n.toFixed(1))
      return `${shown === 0 ? 0 : shown}%`
    }
    return compactNumber(n)
  }
}

function currencySign(currency = 'INR') {
  try {
    return new Intl.NumberFormat('en-IN', { style: 'currency', currency }).formatToParts(0).find(p => p.type === 'currency')?.value ?? ''
  } catch {
    return `${currency} `
  }
}

/**
 * Rows after the page's filters (set by filter bars and chart clicks). A chart leaves out the filter
 * on its own labels, so it keeps every bar and shows the picked one highlighted.
 */
function usePageRows(c: Component, except?: string) {
  const page = usePage()
  const data = useRows(c)
  const rows = useMemo(() => {
    const filters = except ? Object.fromEntries(Object.entries(page.filters).filter(([k]) => k !== except)) : page.filters
    return narrow(data.rows, [], initialView(undefined), filters)
  }, [data.rows, page.filters, except])
  return { ...data, rows, all: data.rows }
}

export function Stat({ c }: { c: Component }) {
  const data = usePageRows(c)
  const o = c.options ?? {}
  const how = (o.measure as Measure) ?? 'count'
  const field = o.valueField as string | undefined
  const raw = data.loading ? null : measure(data.rows, how, field)
  const value = useCountUp(raw)
  const target = toNumber(o.target)
  const format = (o.format as Format) ?? (how === 'count' ? 'number' : 'number')
  const show = fmt(format, o.currency as string | undefined)
  const share = target && raw != null ? Math.max(0, Math.min(1, raw / target)) : null
  const caption = (o.caption as string) || (how === 'count' ? 'rows' : `${how === 'avg' ? 'average' : how} of ${labelOf(field ?? '')}`)
  if (!data.hasSource) return <p className="text-sm text-gray-400">Pick the data to count.</p>
  if (c.variant === 'ring' && share != null) {
    const C = 2 * Math.PI * 34
    return (
      <div className="flex items-center gap-4">
        <svg viewBox="0 0 80 80" className="h-16 w-16 shrink-0 -rotate-90 sm:h-20 sm:w-20">
          <circle cx={40} cy={40} r={34} fill="none" strokeWidth={8} className="stroke-gray-100 dark:stroke-gray-800" />
          <circle cx={40} cy={40} r={34} fill="none" strokeWidth={8} stroke="rgb(var(--mb-accent))" strokeLinecap="round"
            strokeDasharray={`${share * C} ${C}`} className="transition-all duration-700 ease-out" />
        </svg>
        <div className="min-w-0">
          <p className="whitespace-nowrap text-[clamp(1.1rem,1.8vw,1.5rem)] font-semibold tabular-nums text-gray-900 dark:text-gray-100">{value == null ? '—' : show(value)}</p>
          <p className="text-xs text-gray-500">{Math.round(share * 100)}% of {show(target!)}</p>
        </div>
      </div>
    )
  }
  return (
    <div>
      <p className={`font-semibold tabular-nums text-gray-900 dark:text-gray-100 ${data.loading ? 'animate-pulse text-gray-300' : ''} whitespace-nowrap text-[clamp(1.35rem,2.2vw,1.875rem)]`}>
        {value == null ? '—' : show(value)}
      </p>
      <p className="mt-0.5 text-xs text-gray-500">{caption}</p>
      {c.variant === 'meter' && share != null && (
        <div className="mt-3">
          <div className="h-2 overflow-hidden rounded-full bg-gray-100 dark:bg-gray-800">
            <div className="h-full rounded-full bg-[rgb(var(--mb-accent))] transition-all duration-700 ease-out" style={{ width: `${share * 100}%` }} />
          </div>
          <p className="mt-1 text-right text-[11px] text-gray-400">Target {show(target!)}</p>
        </div>
      )}
    </div>
  )
}

export function Chart({ c }: { c: Component }) {
  const page = usePage()
  const o = c.options ?? {}
  const x = (o.xField ?? o.labelField) as string | undefined
  const data = usePageRows(c, o.clickToFilter !== false ? x : undefined)
  const how = (o.measure as Measure) ?? 'count'
  const points = useMemo(() => {
    const p = series(data.rows, x, how, o.valueField as string | undefined)
    if (c.variant === 'line' || c.variant === 'area') return p.sort((a, b) => a.label.localeCompare(b.label, 'en', { numeric: true }))
    return p.sort((a, b) => b.value - a.value).slice(0, 12)
  }, [data.rows, x, how, o.valueField, c.variant])
  const colours = seriesColours(page.theme)
  const format = fmt(o.format as Format | undefined, o.currency as string | undefined)
  const active = x ? (page.filters[x] as string | undefined) ?? null : null
  const onPick = x && o.clickToFilter !== false ? (label: string) => page.setFilter(x, label) : undefined
  if (!data.hasSource) return <p className="text-sm text-gray-400">Pick the data to chart.</p>
  if (!x) return <p className="text-sm text-gray-400">Pick the field for the labels.</p>
  if (data.loading) return <div className="h-40 animate-pulse rounded-lg bg-gray-100 dark:bg-gray-800" />
  if (!points.length) return <p className="py-8 text-center text-sm text-gray-500">No rows to chart.</p>
  const props = { points, colours: c.variant === 'bar' || c.variant === 'line' || c.variant === 'area' ? colours : colours, format, onPick, active }
  return (
    <div>
      {c.variant === 'donut' ? <Donut {...props} />
        : c.variant === 'hbar' ? <SideBars {...props} />
          : c.variant === 'line' || c.variant === 'area' ? <Line {...props} area={c.variant === 'area'} />
            : <Bars {...props} colours={[colours[0]]} />}
      {onPick && <p className="mt-2 text-[11px] text-gray-400">{active ? <>Showing <b>{active}</b> across the page. <button type="button" className="underline" onClick={() => page.setFilter(x, null)}>Show all</button></> : 'Click a part to narrow the whole page to it.'}</p>}
    </div>
  )
}

/** One record. It follows the row picked in another part, or steps through its own rows. */
export function Detail({ c }: { c: Component }) {
  const page = usePage()
  const data = usePageRows(c)
  const follow = c.options?.follow as string | undefined
  const [i, setI] = useState(0)
  const followed = follow ? page.selected[follow] : null
  const row = followed ?? data.rows[Math.min(i, Math.max(data.rows.length - 1, 0))]
  const fields = shownFields(c, row ? [row] : data.rows)
  if (follow && !followed) return <p className="py-6 text-center text-sm text-gray-400">Pick a row to see it here.</p>
  if (!follow && !data.hasSource) return <p className="text-sm text-gray-400">Pick the data to show.</p>
  if (!row) return <p className="py-6 text-center text-sm text-gray-400">{data.loading ? 'Loading…' : 'Nothing to show.'}</p>
  const pager = !follow && data.rows.length > 1 && (
    <div className="mb-2 flex items-center justify-end gap-1 text-xs text-gray-500">
      <button type="button" aria-label="Previous" disabled={i === 0} onClick={() => setI(n => n - 1)} className="rounded p-1 hover:bg-gray-100 disabled:opacity-30 dark:hover:bg-gray-800"><ChevronLeft className="h-3.5 w-3.5" /></button>
      {Math.min(i, data.rows.length - 1) + 1} of {data.rows.length}
      <button type="button" aria-label="Next" disabled={i >= data.rows.length - 1} onClick={() => setI(n => n + 1)} className="rounded p-1 hover:bg-gray-100 disabled:opacity-30 dark:hover:bg-gray-800"><ChevronRight className="h-3.5 w-3.5" /></button>
    </div>
  )
  if (c.kind === 'keyvalue') {
    return (
      <div key={JSON.stringify(row).slice(0, 80)} className="animate-fade-in">
        {pager}
        <dl className={c.variant === 'boxed' ? 'grid grid-cols-2 gap-2' : 'space-y-1.5'}>
          {fields.map(f => (
            <div key={f.field} className={c.variant === 'boxed' ? 'rounded-lg bg-gray-50 p-2 dark:bg-gray-800/60' : 'flex justify-between gap-3 text-sm'}>
              <dt className={c.variant === 'boxed' ? 'text-[11px] text-gray-500' : 'text-gray-500'}>{f.label}</dt>
              <dd className={c.variant === 'boxed' ? 'text-sm font-semibold' : 'text-right'}><Value row={row} f={f} /></dd>
            </div>
          ))}
        </dl>
      </div>
    )
  }
  const [head, ...rest] = fields
  return (
    <div key={JSON.stringify(row).slice(0, 80)} className="animate-fade-in">
      {pager}
      {head && <p className="mb-3 text-xl font-semibold text-gray-900 dark:text-gray-100"><Value row={row} f={head} /></p>}
      <dl className={c.variant === 'two-column' ? 'grid grid-cols-1 gap-x-6 gap-y-3 sm:grid-cols-2' : 'space-y-3'}>
        {rest.map(f => (
          <div key={f.field} className={c.variant === 'sections' ? 'border-l-2 border-[rgb(var(--mb-accent)/0.4)] pl-3' : ''}>
            <dt className="text-xs text-gray-500">{f.label}</dt>
            <dd className="text-sm text-gray-900 dark:text-gray-100"><Value row={row} f={f} /></dd>
          </div>
        ))}
      </dl>
    </div>
  )
}

function FieldInput({ f, value, onChange, choices, required }: { f: FieldRef; value: unknown; onChange: (v: unknown) => void; choices?: string[]; required?: boolean }) {
  const cls = 'w-full rounded-[min(10px,var(--mb-radius))] border border-gray-200 bg-white px-3 py-2 text-sm outline-none transition focus:border-[rgb(var(--mb-accent))] focus:ring-2 focus:ring-[rgb(var(--mb-accent)/0.2)] dark:border-gray-700 dark:bg-gray-900'
  const id = `mbf-${f.field}`
  if (choices?.length) {
    if (choices.length <= 5) {
      return (
        <div role="radiogroup" aria-label={f.label} className="flex flex-wrap gap-1.5">
          {choices.map(ch => (
            <button key={ch} type="button" role="radio" aria-checked={value === ch} onClick={() => onChange(value === ch ? '' : ch)}
              className={`rounded-full border px-3 py-1 text-sm transition ${value === ch ? 'border-[rgb(var(--mb-accent))] bg-[rgb(var(--mb-accent))] text-white' : 'border-gray-200 hover:border-gray-300 dark:border-gray-700'}`}>{ch}</button>
          ))}
        </div>
      )
    }
    return <select id={id} className={cls} value={String(value ?? '')} onChange={e => onChange(e.target.value)} required={required}>
      <option value="">Choose…</option>{choices.map(ch => <option key={ch}>{ch}</option>)}</select>
  }
  if (f.format === 'boolean') {
    return (
      <button type="button" role="switch" aria-checked={!!value} aria-label={f.label} onClick={() => onChange(!value)}
        className={`relative h-6 w-11 rounded-full transition ${value ? 'bg-[rgb(var(--mb-accent))]' : 'bg-gray-200 dark:bg-gray-700'}`}>
        <span className={`absolute top-0.5 h-5 w-5 rounded-full bg-white shadow transition-all ${value ? 'left-[22px]' : 'left-0.5'}`} />
      </button>
    )
  }
  const type = f.format === 'date' ? 'date' : f.format === 'datetime' ? 'datetime-local' : ['number', 'money', 'percent'].includes(f.format) ? 'number'
    : f.format === 'email' ? 'email' : f.format === 'url' ? 'url' : 'text'
  return (
    <div className="relative">
      {f.format === 'money' && <span className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-sm text-gray-400">₹</span>}
      <input id={id} type={type} step="any" required={required} value={String(value ?? '')}
        onChange={e => onChange(type === 'number' && e.target.value !== '' ? Number(e.target.value) : e.target.value)}
        className={`${cls} ${f.format === 'money' ? 'pl-7' : ''}`} />
    </div>
  )
}

/** Asks for details and sends them to its Send button's tool, after confirming when needed. */
export function Form({ c }: { c: Component }) {
  const page = usePage()
  const submit = c.actions.find(a => a.on === 'submit') ?? c.actions[0]
  const choices = (c.options?.choices ?? {}) as Record<string, string[]>
  const required = new Set((c.options?.required as string[] | undefined) ?? [])
  const fields = c.fields.filter(f => !f.hidden)
  const [form, setForm] = useState<Record<string, unknown>>({})
  const [step, setStep] = useState(0)
  const [busy, setBusy] = useState(false)
  const [sent, setSent] = useState(false)
  const steps = c.variant === 'steps' ? chunk(fields, 3) : [fields]
  const shown = steps[Math.min(step, steps.length - 1)] ?? []
  const last = step >= steps.length - 1
  const missing = shown.filter(f => required.has(f.field) && (form[f.field] == null || form[f.field] === ''))
  const send = async () => {
    if (!submit) return
    setBusy(true)
    try {
      const ok = await page.run(c, submit, { form })
      if (ok) {
        setSent(true)
        window.setTimeout(() => setSent(false), 1600)
        if (submit.after.includes('reset') || !submit.after.length) { setForm({}); setStep(0) }
      }
    } finally { setBusy(false) }
  }
  return (
    <form onSubmit={e => { e.preventDefault(); if (missing.length) return; if (last) void send(); else setStep(s => s + 1) }}
      className={c.variant === 'inline' ? 'flex flex-wrap items-end gap-2' : 'space-y-3'}>
      {c.variant === 'steps' && steps.length > 1 && (
        <div className="flex items-center gap-1.5">
          {steps.map((_, i) => <span key={i} className={`h-1.5 flex-1 rounded-full transition-colors ${i <= step ? 'bg-[rgb(var(--mb-accent))]' : 'bg-gray-200 dark:bg-gray-800'}`} />)}
        </div>
      )}
      {shown.map(f => (
        <label key={f.field} className={`block ${c.variant === 'inline' ? 'min-w-[8rem] flex-1' : ''}`}>
          <span className="mb-1 block text-xs font-medium text-gray-600 dark:text-gray-300">{f.label}{required.has(f.field) && <span className="text-red-500"> *</span>}</span>
          <FieldInput f={f} value={form[f.field]} onChange={v => setForm(x => ({ ...x, [f.field]: v }))} choices={choices[f.field]} required={required.has(f.field)} />
        </label>
      ))}
      {!fields.length && <p className="text-sm text-gray-400">Add the questions this form asks.</p>}
      <div className="flex items-center gap-2">
        {c.variant === 'steps' && step > 0 && <button type="button" onClick={() => setStep(s => s - 1)} className="rounded-lg px-3 py-2 text-sm text-gray-600 hover:bg-gray-100 dark:hover:bg-gray-800">Back</button>}
        <button type="submit" disabled={busy || !submit || missing.length > 0}
          className={`inline-flex items-center gap-2 rounded-[min(10px,var(--mb-radius))] px-4 py-2 text-sm font-medium text-white transition active:scale-95 disabled:opacity-50 ${sent ? 'bg-emerald-600' : submit?.style === 'danger' ? 'bg-red-600' : 'bg-[rgb(var(--mb-accent))] hover:brightness-110'}`}>
          {sent ? <><CheckCircle2 className="h-4 w-4" /> Sent</> : last ? submit?.label ?? 'Send' : 'Next'}
        </button>
      </div>
    </form>
  )
}

function chunk<T>(xs: T[], n: number): T[][] {
  const out: T[][] = []
  for (let i = 0; i < xs.length; i += n) out.push(xs.slice(i, i + n))
  return out.length ? out : [[]]
}

export function ButtonPart({ c }: { c: Component }) {
  const page = usePage()
  const [busy, setBusy] = useState<string | null>(null)
  return (
    <div className="flex flex-wrap items-center gap-2">
      {c.actions.map(a => (
        <button key={a.id} type="button" disabled={busy === a.id}
          onClick={async () => { setBusy(a.id); try { await page.run(c, a, { form: {} }) } finally { setBusy(null) } }}
          className={`inline-flex items-center gap-2 rounded-[min(12px,var(--mb-radius))] px-4 py-2.5 text-sm font-semibold shadow-sm transition hover:-translate-y-px hover:shadow-md active:translate-y-0 active:scale-95 disabled:opacity-60 ${
            (c.variant === 'danger' || a.style === 'danger') ? 'bg-red-600 text-white'
              : (c.variant === 'secondary' || a.style === 'secondary') ? 'border border-gray-200 bg-white text-gray-800 dark:border-gray-700 dark:bg-gray-900 dark:text-gray-100'
                : 'bg-[rgb(var(--mb-accent))] text-white'}`}>
          {a.label}
        </button>
      ))}
    </div>
  )
}

/** Chips (or dropdowns) that narrow every part of the page at once. */
export function FilterBar({ c, defs }: { c: Component; defs: { field: string; label: string }[] }) {
  const page = usePage()
  const data = useRows(c)
  const fixed = (c.options?.values ?? {}) as Record<string, string[]>
  const fields = c.fields.length ? c.fields.map(f => ({ field: f.field, label: f.label })) : defs
  const active = Object.entries(page.filters)
  return (
    <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
      {fields.map(f => {
        const values = fixed[f.field]?.length ? fixed[f.field] : distinct(data.rows, f.field, 10).map(d => d.value)
        const cur = page.filters[f.field]
        if (c.variant === 'dropdowns') {
          return (
            <label key={f.field} className="flex items-center gap-1.5 text-sm">
              <span className="text-gray-500">{f.label}</span>
              <select value={String(cur ?? '')} onChange={e => page.setFilter(f.field, e.target.value || null)}
                className="rounded-lg border-gray-200 py-1 text-sm focus:border-[rgb(var(--mb-accent))] focus:ring-[rgb(var(--mb-accent)/0.3)] dark:border-gray-700 dark:bg-gray-900 border bg-white px-2.5 outline-none focus:border-brand-500 focus:ring-2 focus:ring-brand-500/20">
                <option value="">All</option>{values.map(v => <option key={v}>{v}</option>)}
              </select>
            </label>
          )
        }
        return (
          <div key={f.field} className="flex flex-wrap items-center gap-1.5">
            <span className="text-xs font-medium text-gray-500">{f.label}</span>
            <button type="button" onClick={() => page.setFilter(f.field, null)}
              className={`rounded-full px-2.5 py-1 text-xs font-medium transition ${cur == null ? 'bg-[rgb(var(--mb-accent))] text-white' : 'bg-gray-100 text-gray-700 hover:bg-gray-200 dark:bg-gray-800 dark:text-gray-300'}`}>All</button>
            {values.map(v => (
              <button key={v} type="button" onClick={() => page.setFilter(f.field, v)}
                className={`rounded-full px-2.5 py-1 text-xs font-medium transition ${cur === v ? 'bg-[rgb(var(--mb-accent))] text-white shadow-sm' : 'bg-gray-100 text-gray-700 hover:bg-gray-200 dark:bg-gray-800 dark:text-gray-300'}`}>{v}</button>
            ))}
          </div>
        )
      })}
      {active.length > 0 && (
        <div className="ml-auto flex flex-wrap items-center gap-1.5">
          {active.filter(([k]) => !fields.some(f => f.field === k)).map(([k, v]) => (
            <span key={k} className="inline-flex items-center gap-1 rounded-full bg-[rgb(var(--mb-accent)/0.12)] px-2 py-0.5 text-xs text-[rgb(var(--mb-accent))]">
              {labelOf(k)}: {String(v)}
              <button type="button" aria-label={`Clear ${labelOf(k)}`} onClick={() => page.setFilter(k, null)}><X className="h-3 w-3" /></button>
            </span>
          ))}
          <button type="button" onClick={page.clearFilters} className="text-xs text-gray-500 hover:text-gray-800 dark:hover:text-gray-200">Clear all</button>
        </div>
      )}
    </div>
  )
}

export function Section({ c }: { c: Component }) {
  if (c.variant === 'card') {
    return (
      <div className="rounded-[var(--mb-radius)] bg-gradient-to-r from-[rgb(var(--mb-accent))] to-[rgb(var(--mb-accent)/0.7)] px-5 py-4 text-white shadow-sm">
        <h2 className="text-lg font-semibold">{c.title}</h2>
        {c.description && <p className="mt-0.5 text-sm text-white/80">{c.description}</p>}
      </div>
    )
  }
  return (
    <div className="border-b border-gray-200 pb-2 dark:border-gray-800">
      <h2 className="text-lg font-semibold text-gray-900 dark:text-gray-100">{c.title}</h2>
      {c.description && <p className="text-sm text-gray-500">{c.description}</p>}
    </div>
  )
}

/** Plain words; **bold** and blank-line paragraphs are kept. */
export function TextPart({ c }: { c: Component }) {
  const body = String(c.options?.body ?? '')
  const paras = body.split(/\n{2,}/)
  const inner = paras.map((p, i) => (
    <p key={i} className="whitespace-pre-line">
      {p.split(/(\*\*[^*]+\*\*)/g).map((s, j) => (s.startsWith('**') && s.endsWith('**') ? <strong key={j}>{s.slice(2, -2)}</strong> : s))}
    </p>
  ))
  if (c.variant === 'callout') {
    return <div className="flex gap-3 rounded-[var(--mb-radius)] bg-[rgb(var(--mb-accent)/0.08)] p-4 text-sm text-gray-700 dark:text-gray-200"><Info className="mt-0.5 h-4 w-4 shrink-0 text-[rgb(var(--mb-accent))]" /><div className="space-y-2">{inner}</div></div>
  }
  return <div className="space-y-2 text-sm text-gray-700 dark:text-gray-300">{inner}</div>
}

const ALERT = {
  info: { icon: Info, cls: 'border-sky-200 bg-sky-50 text-sky-900 dark:border-sky-900 dark:bg-sky-950/40 dark:text-sky-100' },
  warning: { icon: AlertTriangle, cls: 'border-amber-200 bg-amber-50 text-amber-900 dark:border-amber-900 dark:bg-amber-950/40 dark:text-amber-100' },
  danger: { icon: XCircle, cls: 'border-red-200 bg-red-50 text-red-900 dark:border-red-900 dark:bg-red-950/40 dark:text-red-100' },
  success: { icon: CheckCircle2, cls: 'border-emerald-200 bg-emerald-50 text-emerald-900 dark:border-emerald-900 dark:bg-emerald-950/40 dark:text-emerald-100' },
}

/** Matches rows against a rule; shows only when some match ("3 holdings fell more than 5% today"). */
export function matchRule(rows: Row[], o: Record<string, unknown>): Row[] {
  const field = o.whenField as string | undefined
  const op = (o.whenOp as string) ?? 'any'
  if (!field || op === 'any') return rows
  const want = o.whenValue
  return rows.filter(r => {
    const v = read(r, field)
    const n = toNumber(v), w = toNumber(want)
    switch (op) {
      case 'lt': return n != null && w != null && n < w
      case 'gt': return n != null && w != null && n > w
      case 'eq': return String(v ?? '') === String(want ?? '')
      case 'ne': return String(v ?? '') !== String(want ?? '')
      case 'empty': return v == null || v === ''
      case 'contains': return String(v ?? '').toLowerCase().includes(String(want ?? '').toLowerCase())
      default: return true
    }
  })
}

export function AlertPart({ c, editing }: { c: Component; editing: boolean }) {
  const data = usePageRows(c)
  const [open, setOpen] = useState(false)
  const [gone, setGone] = useState(false)
  const o = c.options ?? {}
  const hits = matchRule(data.rows, o)
  const style = ALERT[c.variant as keyof typeof ALERT] ?? ALERT.info
  const Icon = style.icon
  if (gone || (!editing && data.hasSource && !hits.length)) return null
  const body = String(o.body ?? '{{count}} rows need a look').replace('{{count}}', String(hits.length))
  const title = c.fields[0]
  return (
    <div className={`rounded-[var(--mb-radius)] border px-4 py-3 text-sm animate-fade-in ${style.cls}`}>
      <div className="flex items-start gap-3">
        <Icon className="mt-0.5 h-4 w-4 shrink-0" />
        <div className="flex-1">
          {c.title && <p className="font-semibold">{c.title}</p>}
          <p>{body}</p>
          {title && hits.length > 0 && (
            <button type="button" onClick={() => setOpen(x => !x)} className="mt-1 text-xs font-medium underline-offset-2 hover:underline">{open ? 'Hide' : 'Show'} them</button>
          )}
          {open && title && (
            <div className="mt-2 flex flex-wrap gap-1.5">{hits.slice(0, 20).map((r, i) => <Badge key={i} text={formatValue(read(r, title.field), title.format)} />)}</div>
          )}
        </div>
        {!editing && <button type="button" aria-label="Dismiss" onClick={() => setGone(true)} className="opacity-60 hover:opacity-100"><X className="h-4 w-4" /></button>}
      </div>
    </div>
  )
}
