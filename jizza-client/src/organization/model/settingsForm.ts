import type { OrgCalendar, OrgEscalation, OrgSettings } from '@/organization/types'
import type { SettingsInput } from '@/organization/templateTypes'

/** The settings form's values: numbers are kept as typed so a half-written one does not jump around. */
export interface SettingsForm {
  tz: string
  days: number[]
  start: string
  end: string
  queueUnclaimedPct: string
  reminderPct: string
  pastDuePct: string
  upPct: string
  agentsMayRead: boolean
  agentsMayRemember: boolean
  jobPrefix: string
}

export const DEFAULT_CALENDAR: OrgCalendar = { tz: 'Asia/Kolkata', days: [1, 2, 3, 4, 5], start: '09:30', end: '18:30' }
export const DEFAULT_ESCALATION: OrgEscalation = { queueUnclaimedPct: 25, reminderPct: 75, pastDuePct: 100, upPct: 150 }

export function formOf(s: OrgSettings): SettingsForm {
  const c = s.calendar ?? DEFAULT_CALENDAR
  const e = s.escalation ?? DEFAULT_ESCALATION
  return {
    tz: c.tz, days: [...c.days].sort((a, b) => a - b), start: c.start, end: c.end,
    queueUnclaimedPct: String(e.queueUnclaimedPct), reminderPct: String(e.reminderPct), pastDuePct: String(e.pastDuePct), upPct: String(e.upPct),
    agentsMayRead: s.agentsMayRead, agentsMayRemember: s.agentsMayRemember, jobPrefix: s.jobPrefix,
  }
}

const CLOCK = /^([01]\d|2[0-3]):[0-5]\d$/
const PREFIX = /^[A-Z][A-Z0-9]{1,7}$/

export function validZone(tz: string): boolean {
  try {
    new Intl.DateTimeFormat('en', { timeZone: tz })
    return tz.trim().length > 0
  } catch {
    return false
  }
}

const pct = (v: string) => (/^\d{1,4}$/.test(v.trim()) ? Number(v.trim()) : NaN)

/** The same rules the server applies, so a bad value is told before it is sent. Field name to message. */
export function settingsProblems(f: SettingsForm): Record<string, string> {
  const out: Record<string, string> = {}
  if (!validZone(f.tz)) out.tz = 'Choose a time zone such as Asia/Kolkata.'
  if (f.days.length === 0) out.days = 'Choose at least one working day.'
  if (!CLOCK.test(f.start) || !CLOCK.test(f.end) || f.start >= f.end) out.hours = 'Working hours run from a start to a later end, like 09:30 to 18:30.'
  const [q, r, p, u] = [f.queueUnclaimedPct, f.reminderPct, f.pastDuePct, f.upPct].map(pct)
  if ([q, r, p, u].some(n => !(n >= 1 && n <= 1000))) out.escalation = 'Each notice point is a whole number from 1 to 1000.'
  else if (!(q <= r && r < p && p < u)) out.escalation = 'Notice points must grow: queue, reminder, past due, then up.'
  if (!PREFIX.test(f.jobPrefix.trim())) out.jobPrefix = 'The job number prefix is 2 to 8 capital letters or digits, starting with a letter (for example JOB).'
  return out
}

export function inputOf(f: SettingsForm): SettingsInput {
  return {
    calendar: { tz: f.tz.trim(), days: [...f.days].sort((a, b) => a - b), start: f.start, end: f.end },
    escalation: { queueUnclaimedPct: pct(f.queueUnclaimedPct), reminderPct: pct(f.reminderPct), pastDuePct: pct(f.pastDuePct), upPct: pct(f.upPct) },
    membersAgentsMayRead: f.agentsMayRead,
    membersAgentsMayRemember: f.agentsMayRemember,
    jobPrefix: f.jobPrefix.trim(),
  }
}

export const sameForm = (a: SettingsForm, b: SettingsForm) => JSON.stringify(a) === JSON.stringify(b)
