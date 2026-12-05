import type { CatoFieldDef, CatoRow } from '@/api/cato'

/** What a field holds while it is edited: text for most, true/false for a yes/no, a list as lines. */
export type FormValues = Record<string, string | boolean>

/** Words for the stored choices, so "full_time" reads as "Full time". */
export const CHOICE_WORDS: Record<string, string> = {
  full_time: 'Full time', part_time: 'Part time', in_progress: 'In progress', ctc: 'CTC',
}

export function choiceLabel(v: string): string {
  return CHOICE_WORDS[v] ?? v.charAt(0).toUpperCase() + v.slice(1).replace(/_/g, ' ')
}

const blank = (v: unknown) => v === undefined || v === null || (typeof v === 'string' && v.trim() === '')

/** "2026-12-01" as "2026-12" for a month box. */
const monthOf = (v: unknown) => (typeof v === 'string' ? v.slice(0, 7) : '')

/** A stored instant as the India-time value of a datetime-local box ("2026-12-05T10:30"). */
export function indiaLocal(v: string): string {
  const t = Date.parse(v)
  if (Number.isNaN(t)) return v.slice(0, 16)
  return new Date(t + 330 * 60_000).toISOString().slice(0, 16)
}

/** "Fri 5 Dec, 10:30" in India time. */
export function whenLabel(v: unknown): string {
  if (typeof v !== 'string') return ''
  const t = Date.parse(v)
  if (Number.isNaN(t)) return ''
  return new Date(t).toLocaleString('en-IN', { weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit', hour12: false, timeZone: 'Asia/Kolkata' })
}

/** A stored row (or Cato's filled-in values) as the form's starting values. */
export function startValues(fields: CatoFieldDef[], row: Record<string, unknown> | undefined): FormValues {
  const out: FormValues = {}
  for (const f of fields) {
    const v = row?.[f.name]
    if (f.type === 'bool') { out[f.name] = v === true; continue }
    if (blank(v)) { out[f.name] = ''; continue }
    if (f.type === 'list') out[f.name] = Array.isArray(v) ? v.map(String).join('\n') : String(v)
    else if (f.type === 'month') out[f.name] = monthOf(v)
    else if (f.type === 'datetime') out[f.name] = indiaLocal(String(v))
    else if (f.type === 'enum' && f.values && !f.values.includes(String(v))) out[f.name] = ''
    else out[f.name] = String(v)
  }
  return out
}

/**
 * The body to send. A new row leaves empty fields out; a change sends an empty field as null so it
 * is cleared, and only the fields that changed.
 */
export function bodyOf(fields: CatoFieldDef[], values: FormValues, before?: FormValues): Record<string, unknown> {
  const out: Record<string, unknown> = {}
  for (const f of fields) {
    const v = values[f.name]
    if (before && v === before[f.name]) continue
    if (f.type === 'bool') { out[f.name] = v === true; continue }
    const text = typeof v === 'string' ? v.trim() : ''
    if (!text) { if (before) out[f.name] = f.type === 'list' ? [] : null; continue }
    if (f.type === 'list') out[f.name] = text.split('\n').map(s => s.trim()).filter(Boolean)
    else if (f.type === 'int') out[f.name] = Number(text)
    else if (f.type === 'money') out[f.name] = Number(text.replace(/[^\d.]/g, ''))
    else out[f.name] = text
  }
  return out
}

/** Labels of the required fields still empty. */
export function missing(fields: CatoFieldDef[], values: FormValues): string[] {
  return fields.filter(f => f.required && blank(values[f.name])).map(f => f.label)
}

/** "2026-12-01" as "Dec 2026". */
export function monthLabel(v: unknown): string {
  if (typeof v !== 'string' || v.length < 7) return ''
  const [y, m] = v.split('-').map(Number)
  return new Date(Date.UTC(y, m - 1, 1)).toLocaleString('en-IN', { month: 'short', year: 'numeric', timeZone: 'UTC' })
}

/** "Jun 2021 – now · 3 yrs 6 mos". */
export function spanLabel(row: CatoRow, now = new Date()): string {
  const from = monthLabel(row.startMonth)
  if (!from) return row.endMonth ? `until ${monthLabel(row.endMonth)}` : ''
  const to = row.endMonth ? monthLabel(row.endMonth) : 'now'
  const [fy, fm] = String(row.startMonth).split('-').map(Number)
  const [ty, tm] = row.endMonth ? String(row.endMonth).split('-').map(Number) : [now.getFullYear(), now.getMonth() + 1]
  return `${from} – ${to} · ${durationLabel((ty - fy) * 12 + (tm - fm) + 1)}`
}

export function durationLabel(months: number): string {
  if (months <= 0) return '0 mos'
  const y = Math.floor(months / 12)
  const m = months % 12
  const parts = [y ? `${y} yr${y > 1 ? 's' : ''}` : '', m ? `${m} mo${m > 1 ? 's' : ''}` : '']
  return parts.filter(Boolean).join(' ')
}

/** "₹24,00,000". */
export function rupees(v: unknown): string {
  const n = typeof v === 'number' ? v : Number(v)
  return Number.isFinite(n) ? `₹${n.toLocaleString('en-IN', { maximumFractionDigits: 2 })}` : ''
}

/** Where a row came from, for its badge: Chat · Import · Manual. */
export function sourceLabel(row: CatoRow): string | null {
  if (row.source === 'chat') return 'From chat'
  if (row.source === 'import') return 'Imported'
  if (row.source === 'review') return 'From memory'
  return null
}
