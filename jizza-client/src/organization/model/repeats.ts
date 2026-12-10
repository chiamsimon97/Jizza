import type { BlueprintRepeat, RepeatEvery, RepeatSchedule } from '@/organization/templateTypes'

const DAYS = ['Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday']

const ordinal = (n: number) => {
  const t = n % 100
  if (t >= 11 && t <= 13) return `${n}th`
  return `${n}${({ 1: 'st', 2: 'nd', 3: 'rd' } as Record<number, string>)[n % 10] ?? 'th'}`
}

/** "Every day", "Every Monday", "On the 1st of every month". */
export function scheduleText(s: RepeatSchedule): string {
  if (s.every === 'daily') return 'Every working day'
  if (s.every === 'weekly') return `Every ${DAYS[(s.day ?? 1) - 1] ?? 'week'}`
  return `On the ${ordinal(s.day ?? 1)} of every month`
}

export const EVERY_LABEL: Record<RepeatEvery, string> = { daily: 'Every working day', weekly: 'Every week', monthly: 'Every month' }

/** A start value is typed text, or for a date "this many days after posting". */
export type StartValue = string | { daysAfterPosting: number }

export interface RepeatForm { title: string; every: RepeatEvery; day: number; fromSeatId: string; on: boolean; startValues: Record<string, StartValue> }

const isRelative = (v: unknown): v is { daysAfterPosting: number } =>
  typeof v === 'object' && v !== null && typeof (v as { daysAfterPosting?: unknown }).daysAfterPosting === 'number'

const blank = (v: StartValue | undefined) => v === undefined || (typeof v === 'string' && v.trim() === '')

export function relativeText(v: StartValue | undefined): string | null {
  if (!isRelative(v)) return null
  return v.daysAfterPosting === 0 ? 'the day it is posted' : `${v.daysAfterPosting} day${v.daysAfterPosting === 1 ? '' : 's'} after it is posted`
}

export function emptyRepeat(fromSeatId = ''): RepeatForm {
  return { title: '', every: 'monthly', day: 1, fromSeatId, on: false, startValues: {} }
}

export function formOfRepeat(r: BlueprintRepeat): RepeatForm {
  const values: Record<string, StartValue> = {}
  for (const [k, v] of Object.entries(r.startValues ?? {})) {
    if (isRelative(v)) values[k] = { daysAfterPosting: v.daysAfterPosting }
    else values[k] = typeof v === 'string' ? v : JSON.stringify(v)
  }
  return { title: r.title, every: r.schedule.every, day: r.schedule.day ?? 1, fromSeatId: r.fromSeatId, on: r.on, startValues: values }
}

/** What stops this repeat being saved, or null. */
export function repeatProblem(f: RepeatForm, required: string[]): string | null {
  if (!f.title.trim()) return 'Give the repeat a title.'
  if (!f.fromSeatId) return 'Choose the role it is posted from.'
  if (f.every === 'weekly' && (f.day < 1 || f.day > 7)) return 'Choose a weekday.'
  if (f.every === 'monthly' && (f.day < 1 || f.day > 31)) return 'Choose a day of the month, 1 to 31.'
  if (f.on) {
    const missing = required.filter(k => blank(f.startValues[k]))
    if (missing.length > 0) return `Fill in ${missing.join(', ')} before switching it on.`
  }
  return null
}

export function repeatInput(f: RepeatForm) {
  const schedule: RepeatSchedule = f.every === 'daily' ? { every: 'daily' } : { every: f.every, day: f.day }
  const startValues: Record<string, unknown> = {}
  for (const [k, v] of Object.entries(f.startValues)) {
    if (isRelative(v)) startValues[k] = { daysAfterPosting: Math.max(0, Math.floor(v.daysAfterPosting)) }
    else if (v.trim() !== '') startValues[k] = v.trim()
  }
  return { title: f.title.trim(), startValues, fromSeatId: f.fromSeatId, schedule, on: f.on }
}
