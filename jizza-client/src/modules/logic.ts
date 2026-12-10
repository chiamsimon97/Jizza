import type { Component, FieldRef, Format, Helpers, Row } from './types'

/** A dotted path into a row: "price.last" reads row.price.last (rows from the server are already flat). */
export function read(row: Row | null | undefined, field: string): unknown {
  if (!row || !field) return undefined
  if (field in row) return row[field]
  let cur: unknown = row
  for (const part of field.split('.')) {
    if (cur == null || typeof cur !== 'object') return undefined
    cur = (cur as Record<string, unknown>)[part]
  }
  return cur
}

export function toNumber(v: unknown): number | null {
  if (typeof v === 'number') return Number.isFinite(v) ? v : null
  if (typeof v === 'string' && v.trim() !== '') {
    const n = Number(v.replace(/[,₹$\s%]/g, ''))
    return Number.isFinite(n) ? n : null
  }
  if (typeof v === 'boolean') return v ? 1 : 0
  return null
}

const inr = (n: number, decimals = 0) =>
  new Intl.NumberFormat('en-IN', { maximumFractionDigits: decimals, minimumFractionDigits: decimals }).format(n)

export function compactNumber(n: number): string {
  const abs = Math.abs(n)
  if (abs >= 1e7) return `${(n / 1e7).toFixed(abs >= 1e8 ? 0 : 1)} Cr`
  if (abs >= 1e5) return `${(n / 1e5).toFixed(abs >= 1e6 ? 0 : 1)} L`
  if (abs >= 1e3) return `${(n / 1e3).toFixed(abs >= 1e4 ? 0 : 1)}k`
  return inr(n, abs < 10 && abs % 1 !== 0 ? 2 : 0)
}

function money(n: number, currency = 'INR'): string {
  try {
    return new Intl.NumberFormat(currency === 'INR' ? 'en-IN' : 'en', { style: 'currency', currency, maximumFractionDigits: Math.abs(n) < 100 ? 2 : 0 }).format(n)
  } catch {
    return `${currency} ${inr(n)}`
  }
}

export function relative(date: Date, now = new Date()): string {
  const s = Math.round((date.getTime() - now.getTime()) / 1000)
  const abs = Math.abs(s)
  const [n, unit] = abs < 60 ? [s, 'second'] : abs < 3600 ? [Math.round(s / 60), 'minute'] : abs < 86400 ? [Math.round(s / 3600), 'hour']
    : abs < 86400 * 30 ? [Math.round(s / 86400), 'day'] : abs < 86400 * 365 ? [Math.round(s / (86400 * 30)), 'month'] : [Math.round(s / (86400 * 365)), 'year']
  return new Intl.RelativeTimeFormat('en', { numeric: 'auto' }).format(n, unit as Intl.RelativeTimeFormatUnit)
}

function asDate(v: unknown): Date | null {
  if (v instanceof Date) return v
  if (typeof v !== 'string' && typeof v !== 'number') return null
  const d = new Date(v)
  return Number.isNaN(d.getTime()) ? null : d
}

/** A value as people read it. */
export function formatValue(v: unknown, format: Format = 'text', currency?: string): string {
  if (v == null || v === '') return '—'
  switch (format) {
    case 'number': { const n = toNumber(v); return n == null ? String(v) : inr(n, n % 1 === 0 ? 0 : 2) }
    case 'money': { const n = toNumber(v); return n == null ? String(v) : money(n, currency) }
    case 'percent': {
      const n = toNumber(v)
      if (n == null) return String(v)
      return `${n > 0 ? '+' : ''}${inr(n, Math.abs(n) < 10 ? 2 : 1)}%`
    }
    case 'date': { const d = asDate(v); return d ? d.toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' }) : String(v) }
    case 'datetime': { const d = asDate(v); return d ? d.toLocaleString('en-IN', { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' }) : String(v) }
    case 'relative': { const d = asDate(v); return d ? relative(d) : String(v) }
    case 'boolean': return v === true || v === 'true' || v === 1 ? 'Yes' : 'No'
    default:
      if (Array.isArray(v)) return v.map(x => (typeof x === 'object' ? JSON.stringify(x) : String(x))).join(', ')
      if (typeof v === 'object') return JSON.stringify(v)
      return String(v)
  }
}

/** Positive and negative numbers get a colour in tables and cards. */
export function tone(v: unknown, format: Format): 'good' | 'bad' | null {
  if (format !== 'percent' && format !== 'money' && format !== 'number') return null
  const n = toNumber(v)
  if (n == null || n === 0 || format === 'number') return null
  if (format === 'money') return null
  return n > 0 ? 'good' : 'bad'
}

// ── Narrowing, sorting, grouping ───────────────────────────────────────────

export interface ViewState {
  search: string
  /** field → chosen values (empty = all). */
  chips: Record<string, string[]>
  sort: { field: string | null; dir: 'asc' | 'desc' }
  groupBy: string | null
}

export function initialView(h: Helpers | undefined): ViewState {
  return {
    search: '',
    chips: {},
    sort: { field: h?.sort?.field ?? null, dir: h?.sort?.dir ?? 'asc' },
    groupBy: h?.groupBy ?? null,
  }
}

export function compare(a: unknown, b: unknown): number {
  if (a == null && b == null) return 0
  if (a == null) return 1
  if (b == null) return -1
  const na = toNumber(a), nb = toNumber(b)
  if (na != null && nb != null && typeof a !== 'boolean') return na - nb
  const da = typeof a === 'string' && /^\d{4}-\d{2}-\d{2}/.test(a) ? Date.parse(a) : NaN
  const db = typeof b === 'string' && /^\d{4}-\d{2}-\d{2}/.test(b) ? Date.parse(b) : NaN
  if (!Number.isNaN(da) && !Number.isNaN(db)) return da - db
  return String(a).localeCompare(String(b), 'en', { numeric: true, sensitivity: 'base' })
}

/** Rows after the search box, the chips and the sort. Search looks in every shown field. */
export function narrow(rows: Row[], fields: FieldRef[], v: ViewState, pageFilters: Record<string, unknown> = {}): Row[] {
  const q = v.search.trim().toLowerCase()
  const searchIn = fields.length ? fields.map(f => f.field) : Object.keys(rows[0] ?? {})
  let out = rows.filter(r => {
    for (const [field, want] of Object.entries(pageFilters)) {
      if (want == null || want === '' || (Array.isArray(want) && want.length === 0)) continue
      const has = read(r, field)
      if (has === undefined) continue
      if (Array.isArray(want) ? !want.map(String).includes(String(has)) : String(has) !== String(want)) return false
    }
    for (const [field, chosen] of Object.entries(v.chips)) {
      if (chosen.length && !chosen.includes(String(read(r, field) ?? '—'))) return false
    }
    if (!q) return true
    return searchIn.some(f => String(read(r, f) ?? '').toLowerCase().includes(q))
  })
  if (v.sort.field) {
    const f = v.sort.field
    const dir = v.sort.dir === 'desc' ? -1 : 1
    out = [...out].sort((a, b) => dir * compare(read(a, f), read(b, f)))
  }
  return out
}

/** The distinct values of a field with how many rows hold each, most common first. */
export function distinct(rows: Row[], field: string, limit = 12): { value: string; count: number }[] {
  const counts = new Map<string, number>()
  for (const r of rows) {
    const v = String(read(r, field) ?? '—')
    counts.set(v, (counts.get(v) ?? 0) + 1)
  }
  return [...counts.entries()].map(([value, count]) => ({ value, count }))
    .sort((a, b) => b.count - a.count || a.value.localeCompare(b.value)).slice(0, limit)
}

export function group(rows: Row[], field: string | null): { key: string; rows: Row[] }[] {
  if (!field) return [{ key: '', rows }]
  const map = new Map<string, Row[]>()
  for (const r of rows) {
    const k = String(read(r, field) ?? '—')
    const list = map.get(k)
    if (list) list.push(r)
    else map.set(k, [r])
  }
  return [...map.entries()].map(([key, rs]) => ({ key, rows: rs }))
}

export type Measure = 'count' | 'sum' | 'avg' | 'min' | 'max' | 'latest'

export function measure(rows: Row[], how: Measure, field?: string): number | null {
  if (how === 'count') return rows.length
  if (!field) return null
  const nums = rows.map(r => toNumber(read(r, field))).filter((n): n is number => n != null)
  if (!nums.length) return null
  switch (how) {
    case 'sum': return nums.reduce((a, b) => a + b, 0)
    case 'avg': return nums.reduce((a, b) => a + b, 0) / nums.length
    case 'min': return Math.min(...nums)
    case 'max': return Math.max(...nums)
    case 'latest': return nums[nums.length - 1]
  }
}

/** Points for a chart: each x value (or label) with the measure of its rows. */
export function series(rows: Row[], xField: string | undefined, how: Measure, valueField?: string): { label: string; value: number }[] {
  if (!xField) return []
  return group(rows, xField).map(g => ({ label: g.key, value: measure(g.rows, how, valueField) ?? 0 }))
}

export function rowKey(row: Row, i: number): string {
  const id = row._id ?? row.id ?? row.key
  return id != null ? String(id) : `#${i}`
}

/** Fields worth showing when the builder hasn't picked any. */
export function shownFields(c: Component, rows: Row[]): FieldRef[] {
  const picked = c.fields.filter(f => !f.hidden)
  if (picked.length) return picked
  const first = rows[0]
  if (!first) return []
  return Object.keys(first).filter(k => k !== '_id').slice(0, 6)
    .map(k => ({ field: k, label: labelOf(k), format: 'text' as Format }))
}

export function labelOf(name: string): string {
  const last = name.split('.').pop() ?? name
  const spaced = last.replace(/_/g, ' ').replace(/([a-z0-9])([A-Z])/g, '$1 $2').trim()
  return spaced.charAt(0).toUpperCase() + spaced.slice(1).toLowerCase()
}

/** Fills {{ row.x }}, {{ form.x }} and {{ filter.x }} the way the server does, for the confirm preview. */
export function render(template: string, scope: Record<string, unknown>): unknown {
  const whole = template.match(/^\s*\{\{\s*([A-Za-z_][A-Za-z0-9_.]*)\s*}}\s*$/)
  const lookup = (path: string) => {
    const [head, ...rest] = path.split('.')
    return read(scope[head] as Row, rest.join('.'))
  }
  if (whole) return lookup(whole[1])
  return template.replace(/\{\{\s*([A-Za-z_][A-Za-z0-9_.]*)\s*}}/g, (_, p: string) => {
    const v = lookup(p)
    return v == null ? '' : String(v)
  })
}

/** A slot's field on a card or list item, else the n-th shown field. */
export function slot(fields: FieldRef[], name: string, fallbackIndex: number): FieldRef | undefined {
  return fields.find(f => f.slot === name) ?? (fields.some(f => f.slot) ? undefined : fields[fallbackIndex])
}

export function newId(prefix: string, taken: Iterable<string>): string {
  const used = new Set(taken)
  for (let i = 1; ; i++) {
    const id = `${prefix}${i}`
    if (!used.has(id)) return id
  }
}
