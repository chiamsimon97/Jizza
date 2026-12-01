import type { JobField } from '@/organization/jobTypes'

/** The kinds of field a start form or a contract holds (spec 2.7). */
export type FieldKind = 'text' | 'long_text' | 'number' | 'money' | 'date' | 'link' | 'file' | 'choice' | 'person' | 'unit' | 'text_list'

const KINDS: FieldKind[] = ['text', 'long_text', 'number', 'money', 'date', 'link', 'file', 'choice', 'person', 'unit', 'text_list']

/** The server writes a type in capitals (`LONG_TEXT`); a blueprint writes it in lower case. */
export function kindOf(field: { type: string }): FieldKind {
  const t = field.type.toLowerCase() as FieldKind
  return KINDS.includes(t) ? t : 'text'
}

/** What a person has typed, by field key. A list is one item per line; a person is "Name <email>". */
export type FormValues = Record<string, string>

export const TEXT_MAX = 20_000
export const LINK_MAX = 2000
export const LIST_MAX = 100
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i

export const blank = (raw: string | undefined) => !raw || raw.trim() === ''

/** A person value as one line: "Asha Rao <asha@example.com>", or just the name. */
export function personText(v: unknown): string {
  if (!v || typeof v !== 'object') return ''
  const p = v as { name?: unknown; email?: unknown }
  const name = typeof p.name === 'string' ? p.name : ''
  const email = typeof p.email === 'string' ? p.email : ''
  return email ? `${name} <${email}>`.trim() : name
}

/** The text a saved value shows as in its input. */
export function textOf(field: JobField, v: unknown): string {
  if (v === null || v === undefined) return ''
  switch (kindOf(field)) {
    case 'person': return personText(v)
    case 'text_list': return Array.isArray(v) ? v.filter(x => typeof x === 'string').join('\n') : ''
    default: return typeof v === 'string' || typeof v === 'number' ? String(v) : ''
  }
}

/** The form's starting values: what was saved (a draft, or the start form's values), else empty. */
export function initialValues(fields: JobField[], saved?: Record<string, unknown> | null): FormValues {
  const out: FormValues = {}
  for (const f of fields) out[f.key] = textOf(f, saved?.[f.key])
  return out
}

const isRealDate = (s: string) => {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(s)) return false
  const d = new Date(`${s}T00:00:00Z`)
  return !Number.isNaN(d.getTime()) && d.toISOString().slice(0, 10) === s
}

/** The lines of a list field, trimmed, with empty lines dropped. */
export const listItems = (raw: string) => raw.split('\n').map(x => x.trim()).filter(Boolean)

/** What is wrong with one filled-in value, in plain words; null when it is fine. Mirrors the server's checks. */
export function fieldError(field: JobField, raw: string | undefined): string | null {
  if (blank(raw)) return null
  const text = raw!.trim()
  switch (kindOf(field)) {
    case 'text': case 'long_text':
      return text.length > TEXT_MAX ? `${field.label} is limited to ${TEXT_MAX} characters.` : null
    case 'number': case 'money':
      return Number.isFinite(Number(text)) ? null : `${field.label} must be a number.`
    case 'date':
      return isRealDate(text) ? null : `${field.label} must be a date like 2026-12-31.`
    case 'link':
      return /^https?:\/\//.test(text) && text.length <= LINK_MAX ? null : `${field.label} must be a link starting with https://.`
    case 'file':
      return UUID.test(text) ? null : `${field.label} must be a file you added.`
    case 'unit':
      return UUID.test(text) ? null : `${field.label} must be the id of a unit.`
    case 'choice':
      return (field.choices ?? []).includes(text) ? null : `${field.label} must be one of: ${(field.choices ?? []).join(', ')}.`
    case 'person':
      return text.replace(/<[^>]*>/, '').trim() ? null : `${field.label} needs a name.`
    case 'text_list': {
      const items = listItems(raw!)
      if (items.length > LIST_MAX) return `${field.label} may hold up to ${LIST_MAX} lines.`
      return items.some(i => i.length > 2000) ? `Each line of ${field.label} must be short.` : null
    }
  }
}

/** Errors by field key. With `requireAll`, a required field left empty is an error too (a hand-back, a posted form). */
export function validate(fields: JobField[], values: FormValues, requireAll: boolean): Record<string, string> {
  const errors: Record<string, string> = {}
  for (const f of fields) {
    const raw = values[f.key]
    if (blank(raw)) {
      if (requireAll && f.required) errors[f.key] = `Fill in ${f.label}.`
      continue
    }
    const e = fieldError(f, raw)
    if (e) errors[f.key] = e
  }
  return errors
}

/** The required fields still empty. */
export const missingRequired = (fields: JobField[], values: FormValues) => fields.filter(f => f.required && blank(values[f.key]))

/** Hand back stays off until every required field is filled and nothing filled is wrong. */
export const canHandBack = (fields: JobField[], values: FormValues) => Object.keys(validate(fields, values, true)).length === 0

/**
 * What the server is sent: filled fields only, each in its type. A person left as it was keeps the member it
 * named; a changed one is a name and, when given, an email.
 */
export function toPayload(fields: JobField[], values: FormValues, saved?: Record<string, unknown> | null): Record<string, unknown> {
  const out: Record<string, unknown> = {}
  for (const f of fields) {
    const raw = values[f.key]
    if (blank(raw)) continue
    const text = raw.trim()
    switch (kindOf(f)) {
      case 'number': case 'money': out[f.key] = Number(text); break
      case 'text_list': out[f.key] = listItems(raw); break
      case 'person': {
        const before = saved?.[f.key]
        if (before && typeof before === 'object' && personText(before) === text) { out[f.key] = before; break }
        const m = /^(.*?)\s*<([^>]*)>\s*$/.exec(text)
        out[f.key] = m ? { name: m[1].trim(), email: m[2].trim() } : { name: text }
        break
      }
      case 'text': case 'long_text': out[f.key] = raw; break
      default: out[f.key] = text
    }
  }
  return out
}

/** A saved value as a line of text for reading: dates as they are, lists with commas, people by name. */
export function display(field: { type: string; choices?: string[] }, v: unknown): string {
  if (v === null || v === undefined || v === '') return '—'
  switch (kindOf(field)) {
    case 'person': return personText(v) || '—'
    case 'text_list': return Array.isArray(v) ? v.join(', ') : String(v)
    case 'money': return typeof v === 'number' ? `₹${v.toLocaleString('en-IN')}` : String(v)
    case 'file': return 'A file'
    default: return typeof v === 'object' ? JSON.stringify(v) : String(v)
  }
}
