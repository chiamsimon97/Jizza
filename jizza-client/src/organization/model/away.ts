import type { AwayInput, AwayView } from '@/organization/types'

/** Today as "2026-12-01" in the organization's zone: leave days are days in that zone (spec 2.3). */
export function dayIn(now: number, zone: string | null | undefined): string {
  try {
    return new Intl.DateTimeFormat('en-CA', { timeZone: zone || undefined, year: 'numeric', month: '2-digit', day: '2-digit' }).format(new Date(now))
  } catch {
    return new Date(now).toISOString().slice(0, 10)
  }
}

export type AwayStatus = 'none' | 'upcoming' | 'away'

export function awayStatus(a: Pick<AwayView, 'awayFrom' | 'awayTo'> | null | undefined, today: string): AwayStatus {
  if (!a?.awayFrom) return 'none'
  if (a.awayTo && today > a.awayTo) return 'none'
  return today >= a.awayFrom ? 'away' : 'upcoming'
}

const shortDay = (day: string) => {
  const d = new Date(`${day}T12:00:00`)
  return Number.isNaN(d.getTime()) ? day : d.toLocaleDateString(undefined, { day: 'numeric', month: 'short' })
}

/**
 * The away state of a seat's holder in words: "Out of office until 12 Dec, Ravi Kumar stands in". Null when the
 * person is not away and has no leave coming.
 */
export function awayLine(a: AwayView | null | undefined, today: string): string | null {
  const status = awayStatus(a, today)
  if (status === 'none' || !a?.awayFrom) return null
  const stand = a.standInName ? `${a.standInName} stands in` : 'nobody stands in'
  if (status === 'away') return a.awayTo ? `Out of office until ${shortDay(a.awayTo)}, ${stand}` : `Out of office, ${stand}`
  return `Out of office from ${shortDay(a.awayFrom)}${a.awayTo ? ` to ${shortDay(a.awayTo)}` : ''}, ${stand}`
}

export interface LeaveForm { from: string; to: string; standIn: string; moveUnstarted: boolean }

/** What is wrong with the dates and the stand-in, in words; null when the leave can be previewed. */
export function leaveProblem(f: LeaveForm, personId: string): string | null {
  if (!f.from) return f.to ? 'Say the day the leave starts.' : 'Choose the day the leave starts.'
  if (f.to && f.to < f.from) return 'The leave can’t end before it starts.'
  if (f.standIn && f.standIn === personId) return 'A person can’t stand in for themself.'
  return null
}

/** The body the server takes. Both dates empty clears the leave. */
export function leaveBody(f: LeaveForm): AwayInput {
  const cleared = !f.from
  return {
    awayFrom: f.from || null,
    awayTo: f.to || null,
    standInUserId: cleared ? null : f.standIn || null,
    moveUnstarted: !cleared && f.moveUnstarted,
  }
}

export const formOf = (a: AwayView | null | undefined): LeaveForm => ({
  from: a?.awayFrom ?? '', to: a?.awayTo ?? '', standIn: a?.standInUserId ?? '', moveUnstarted: a?.moveUnstarted ?? false,
})
