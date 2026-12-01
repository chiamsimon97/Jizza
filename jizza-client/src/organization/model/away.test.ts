import { describe, expect, it } from 'vitest'
import type { AwayView } from '@/organization/types'
import { awayLine, awayStatus, dayIn, formOf, leaveBody, leaveProblem } from './away'

const view = (extra: Partial<AwayView> = {}): AwayView => ({
  userId: 'u-ravi', name: 'Ravi Kumar', awayFrom: '2026-12-01', awayTo: '2026-12-12', standInUserId: 'u-asha', standInName: 'Asha Rao', moveUnstarted: false, ...extra,
})

describe('dayIn', () => {
  it('gives the day in the organization’s zone', () => {
    const t = Date.parse('2026-12-01T20:00:00Z')
    expect(dayIn(t, 'Asia/Kolkata')).toBe('2026-12-02')
    expect(dayIn(t, 'America/New_York')).toBe('2026-12-01')
    expect(dayIn(t, 'Not/AZone')).toBe('2026-12-01')
  })
})

describe('awayStatus and awayLine', () => {
  it('is away inside the dates, upcoming before them, and nothing after', () => {
    expect(awayStatus(view(), '2026-12-05')).toBe('away')
    expect(awayStatus(view(), '2026-11-30')).toBe('upcoming')
    expect(awayStatus(view(), '2026-12-13')).toBe('none')
    expect(awayStatus(view({ awayFrom: null, awayTo: null }), '2026-12-05')).toBe('none')
    expect(awayStatus(null, '2026-12-05')).toBe('none')
    expect(awayStatus(view({ awayTo: null }), '2027-06-01')).toBe('away')
  })
  it('says who stands in', () => {
    expect(awayLine(view(), '2026-12-05')).toMatch(/^Out of office until .*12.*, Asha Rao stands in$/)
    expect(awayLine(view(), '2026-11-30')).toMatch(/^Out of office from .*1.* to .*12.*, Asha Rao stands in$/)
    expect(awayLine(view({ standInName: null, standInUserId: null }), '2026-12-05')).toMatch(/nobody stands in$/)
    expect(awayLine(view(), '2027-01-01')).toBeNull()
  })
})

describe('the leave form', () => {
  const form = { from: '2026-12-01', to: '2026-12-12', standIn: 'u-asha', moveUnstarted: true }
  it('finds what is wrong before asking for a preview', () => {
    expect(leaveProblem(form, 'u-ravi')).toBeNull()
    expect(leaveProblem({ ...form, from: '' }, 'u-ravi')).toMatch(/Say the day the leave starts/)
    expect(leaveProblem({ ...form, to: '2026-11-30' }, 'u-ravi')).toMatch(/can’t end before it starts/)
    expect(leaveProblem({ ...form, standIn: 'u-ravi' }, 'u-ravi')).toMatch(/themself/)
    expect(leaveProblem({ ...form, to: '' }, 'u-ravi')).toBeNull()
  })
  it('sends the move flag only with a leave, and clears with both dates empty', () => {
    expect(leaveBody(form)).toEqual({ awayFrom: '2026-12-01', awayTo: '2026-12-12', standInUserId: 'u-asha', moveUnstarted: true })
    expect(leaveBody({ ...form, moveUnstarted: false }).moveUnstarted).toBe(false)
    expect(leaveBody({ from: '', to: '', standIn: 'u-asha', moveUnstarted: true })).toEqual({ awayFrom: null, awayTo: null, standInUserId: null, moveUnstarted: false })
    expect(leaveBody({ ...form, standIn: '' }).standInUserId).toBeNull()
  })
  it('fills the form from what the server holds', () => {
    expect(formOf(view({ moveUnstarted: true }))).toEqual(form)
    expect(formOf(null)).toEqual({ from: '', to: '', standIn: '', moveUnstarted: false })
  })
})
