import type { OrgCalendar, OrgEscalation, OrgHoliday } from '@/organization/types'

const NAMES = ['Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday']

/** "Monday to Friday", "Monday, Wednesday and Friday", "every day". Days run from 1 (Monday) to 7 (Sunday). */
export function workingDaysText(days: number[]): string {
  const sorted = [...new Set(days)].filter(d => d >= 1 && d <= 7).sort((a, b) => a - b)
  if (sorted.length === 0) return 'no working days'
  if (sorted.length === 7) return 'every day'
  const run = sorted.length > 2 && sorted[sorted.length - 1] - sorted[0] === sorted.length - 1
  if (run) return `${NAMES[sorted[0] - 1]} to ${NAMES[sorted[sorted.length - 1] - 1]}`
  const names = sorted.map(d => NAMES[d - 1])
  return names.length === 1 ? names[0] : `${names.slice(0, -1).join(', ')} and ${names[names.length - 1]}`
}

export const calendarText = (c: OrgCalendar) => `${workingDaysText(c.days)}, ${c.start} to ${c.end} (${c.tz})`

/** The notice points in words: "25% of the time, the reminder at 75%, past due at 100%, the next unit up at 150%". */
export function escalationText(e: OrgEscalation): string[] {
  return [
    `Unclaimed in a shared queue: told at ${e.queueUnclaimedPct}% of the time`,
    `Reminder to the holder: ${e.reminderPct}%`,
    `Past due, and the role it reports to is told: ${e.pastDuePct}%`,
    `The head of the next team up is told: ${e.upPct}%`,
  ]
}

/** Holidays by day, soonest first. */
export const sortHolidays = (list: OrgHoliday[]) => [...list].sort((a, b) => a.day.localeCompare(b.day) || a.name.localeCompare(b.name))

/** A holiday needs a day and a name, and a day not already on the list. */
export function holidayProblem(day: string, name: string, existing: OrgHoliday[]): string | null {
  if (!day) return 'Choose the day.'
  if (!name.trim()) return 'Give the holiday a name.'
  if (existing.some(h => h.day === day)) return 'That day is already on the list.'
  return null
}
