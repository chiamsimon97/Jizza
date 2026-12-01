import type { RunStatus } from '@/organization/jobTypes'
import type { OrgEscalation } from '@/organization/types'

/** Jizza's own notice points (spec 2.9), used until the account's settings have been read. */
export const DEFAULT_ESCALATION: OrgEscalation = { queueUnclaimedPct: 25, reminderPct: 75, pastDuePct: 100, upPct: 150 }

export type ClockState = 'on_track' | 'due_soon' | 'past_due' | 'none' | 'finished'

export interface ClockModel {
  state: ClockState
  /** The state in words: "On track", "Due soon", "Past due", "No clock". */
  label: string
  /** How much of the time from entering the stage to its due time has gone, in percent; null without a clock. */
  share: number | null
}

const OPEN: RunStatus[] = ['waiting', 'queued', 'active']

export const isOpenStage = (status: string | null | undefined) => status == null || OPEN.includes(status as RunStatus)

const LABEL: Record<ClockState, string> = {
  on_track: 'On track', due_soon: 'Due soon', past_due: 'Past due', none: 'No clock', finished: 'Due',
}

/** A percentage the server did not send, or sent badly, is the default one. */
function point(value: number | undefined, fallback: number) {
  return typeof value === 'number' && Number.isFinite(value) && value > 0 ? value : fallback
}

/**
 * The clock of one stage. The reminder point is a share of the time from entering the stage to its due time
 * (75% by default): before it the stage is on track, from it the stage is due soon, and from the past-due point
 * (100%) it is past due. A stage that is not open any more has no state to speak of. A stage with no due time has no clock.
 */
export function clockModel(input: {
  enteredAt: string
  dueAt: string | null | undefined
  status?: string | null
  now?: number
  escalation?: Partial<OrgEscalation> | null
}): ClockModel {
  if (!input.dueAt) return { state: 'none', label: LABEL.none, share: null }
  const due = Date.parse(input.dueAt)
  if (!Number.isFinite(due)) return { state: 'none', label: LABEL.none, share: null }
  if (!isOpenStage(input.status)) return { state: 'finished', label: LABEL.finished, share: null }
  const now = input.now ?? Date.now()
  const entered = Date.parse(input.enteredAt)
  const reminder = point(input.escalation?.reminderPct, DEFAULT_ESCALATION.reminderPct)
  const pastDue = point(input.escalation?.pastDuePct, DEFAULT_ESCALATION.pastDuePct)
  const span = due - entered
  // A stage entered at or after its due time (a By-date clock that is already late) has no span to measure.
  const share = Number.isFinite(entered) && span > 0 ? Math.round(((now - entered) / span) * 1000) / 10 : now >= due ? 100 : 0
  const state: ClockState = share >= pastDue ? 'past_due' : share >= reminder ? 'due_soon' : 'on_track'
  return { state, label: LABEL[state], share }
}

/** The state of the stage that is closest to being late, for a job's header. */
const RANK: Record<ClockState, number> = { past_due: 4, due_soon: 3, on_track: 2, none: 1, finished: 0 }

export function worstClock(models: ClockModel[]): ClockModel | null {
  let worst: ClockModel | null = null
  for (const m of models) if (!worst || RANK[m.state] > RANK[worst.state]) worst = m
  return worst
}

/** "likely late by 1.5 working days": only when the server says the job is late. */
export function lateText(lateByWorkingDays: number | null | undefined): string | null {
  if (lateByWorkingDays == null || !(lateByWorkingDays > 0)) return null
  return `Likely late by ${workingDays(lateByWorkingDays)}`
}

/** "1 working day", "1.5 working days": one decimal at most, and none when it is whole. */
export function workingDays(n: number): string {
  const rounded = Math.round(n * 10) / 10
  const text = Number.isInteger(rounded) ? String(rounded) : rounded.toFixed(1)
  return `${text} working ${rounded === 1 ? 'day' : 'days'}`
}
