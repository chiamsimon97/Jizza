import { describe, expect, it } from 'vitest'
import { DEFAULT_ESCALATION, clockModel, lateText, worstClock, workingDays } from './clock'

const entered = '2026-12-01T00:00:00Z'
const due = '2026-12-01T10:00:00Z'
const at = (hours: number) => Date.parse(entered) + hours * 3_600_000

describe('clockModel', () => {
  it('says nothing is running when the stage has no due time', () => {
    expect(clockModel({ enteredAt: entered, dueAt: null, status: 'active', now: at(5) })).toEqual({ state: 'none', label: 'No clock', share: null })
    expect(clockModel({ enteredAt: entered, dueAt: undefined, now: at(5) }).state).toBe('none')
    expect(clockModel({ enteredAt: entered, dueAt: 'soon', now: at(5) }).state).toBe('none')
  })

  it('is on track before the reminder point', () => {
    const m = clockModel({ enteredAt: entered, dueAt: due, status: 'active', now: at(7.4) })
    expect(m).toEqual({ state: 'on_track', label: 'On track', share: 74 })
  })

  it('is due soon from the reminder point (75% by default) until it is due', () => {
    expect(clockModel({ enteredAt: entered, dueAt: due, status: 'waiting', now: at(7.5) }).state).toBe('due_soon')
    expect(clockModel({ enteredAt: entered, dueAt: due, status: 'queued', now: at(9.9) })).toMatchObject({ state: 'due_soon', label: 'Due soon' })
  })

  it('is past due at the due time and after', () => {
    expect(clockModel({ enteredAt: entered, dueAt: due, status: 'active', now: at(10) }).state).toBe('past_due')
    expect(clockModel({ enteredAt: entered, dueAt: due, status: 'active', now: at(30) })).toMatchObject({ state: 'past_due', label: 'Past due' })
  })

  it('uses the account’s own points', () => {
    const escalation = { ...DEFAULT_ESCALATION, reminderPct: 50, pastDuePct: 90 }
    expect(clockModel({ enteredAt: entered, dueAt: due, now: at(4.9), escalation }).state).toBe('on_track')
    expect(clockModel({ enteredAt: entered, dueAt: due, now: at(5), escalation }).state).toBe('due_soon')
    expect(clockModel({ enteredAt: entered, dueAt: due, now: at(9), escalation }).state).toBe('past_due')
  })

  it('falls back to the default point when a setting is missing', () => {
    expect(clockModel({ enteredAt: entered, dueAt: due, now: at(8), escalation: { reminderPct: 0 } }).state).toBe('due_soon')
    expect(clockModel({ enteredAt: entered, dueAt: due, now: at(8), escalation: null }).state).toBe('due_soon')
  })

  it('treats a stage entered after its due time as past due, and one entered at it as not yet', () => {
    expect(clockModel({ enteredAt: due, dueAt: entered, now: Date.parse(due) }).state).toBe('past_due')
    expect(clockModel({ enteredAt: due, dueAt: due, now: Date.parse(entered) }).state).toBe('on_track')
  })

  it('has no state for a stage that is finished', () => {
    expect(clockModel({ enteredAt: entered, dueAt: due, status: 'done', now: at(50) })).toEqual({ state: 'finished', label: 'Due', share: null })
    expect(clockModel({ enteredAt: entered, dueAt: due, status: 'sent_back', now: at(50) }).state).toBe('finished')
  })
})

describe('worstClock', () => {
  it('picks the stage closest to being late', () => {
    const m = (state: Parameters<typeof worstClock>[0][number]['state']) => ({ state, label: state, share: null })
    expect(worstClock([m('on_track'), m('past_due'), m('due_soon')])?.state).toBe('past_due')
    expect(worstClock([m('none'), m('on_track')])?.state).toBe('on_track')
    expect(worstClock([])).toBeNull()
  })
})

describe('lateText', () => {
  it('speaks only when the server says the job is late', () => {
    expect(lateText(null)).toBeNull()
    expect(lateText(undefined)).toBeNull()
    expect(lateText(0)).toBeNull()
    expect(lateText(1.5)).toBe('Likely late by 1.5 working days')
    expect(lateText(1)).toBe('Likely late by 1 working day')
  })
  it('rounds to one decimal', () => {
    expect(workingDays(2.04)).toBe('2 working days')
    expect(workingDays(0.26)).toBe('0.3 working days')
  })
})
