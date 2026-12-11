import { describe, expect, it } from 'vitest'
import { emptyPost, hasErrors, postErrors, postPayload, seatToPostFrom, startable, today } from './post'
import { jf } from './jobFixtures'
import { summary } from './blueprintFixtures'

const seat = (id: string, title = 'Delivery Manager') => ({ id, title, unitId: 'u-1', unitName: 'Delivery', positionName: null })
const NOW = new Date(2026, 11, 16)

describe('which blueprints can be started', () => {
  it('lists published blueprints the server says the person may start', () => {
    const list = [
      summary({ id: 'a', canStart: true, currentVersion: 4 }),
      summary({ id: 'b', canStart: false, currentVersion: 2 }),
      summary({ id: 'c', canStart: true, currentVersion: null, status: 'draft' }),
      summary({ id: 'd', canStart: true, currentVersion: 1, status: 'archived' }),
    ]
    expect(startable(list).map(b => b.id)).toEqual(['a'])
    expect(startable(undefined)).toEqual([])
  })
})

describe('which role a job is posted from', () => {
  it('takes the only role, asks when there are several, and allows none for the Owner', () => {
    expect(seatToPostFrom([], '')).toEqual({ seatId: null, mustChoose: false })
    expect(seatToPostFrom([seat('s1')], '')).toEqual({ seatId: 's1', mustChoose: false })
    expect(seatToPostFrom([seat('s1'), seat('s2')], '')).toEqual({ seatId: null, mustChoose: true })
    expect(seatToPostFrom([seat('s1'), seat('s2')], 's2')).toEqual({ seatId: 's2', mustChoose: true })
    expect(seatToPostFrom([seat('s1'), seat('s2')], 'gone')).toEqual({ seatId: null, mustChoose: true })
  })
})

describe('the post-a-job form', () => {
  const fields = [jf('what'), jf('why', 'LONG_TEXT'), jf('target_date', 'DATE', false)]
  const base = { ...emptyPost('bp'), title: 'UPI autopay', values: { what: 'UPI', why: 'Fewer failures' } }

  it('needs a title and every required field of the start form', () => {
    const e = postErrors({ ...emptyPost('bp'), values: { what: 'x' } }, fields, [seat('s1')], NOW)
    expect(e.title).toBe('Give the job a title.')
    expect(e.fields).toEqual({ why: 'Fill in why.' })
    expect(hasErrors(e)).toBe(true)
    expect(hasErrors(postErrors(base, fields, [seat('s1')], NOW))).toBe(false)
  })

  it('refuses a type that does not fit, a wanted-by in the past and a long title', () => {
    const e = postErrors({ ...base, title: 'x'.repeat(201), wantedBy: '2026-12-01', values: { ...base.values, target_date: 'soon' } }, fields, [seat('s1')], NOW)
    expect(e.title).toMatch(/200/)
    expect(e.wantedBy).toMatch(/passed/)
    expect(e.fields.target_date).toMatch(/must be a date/)
    expect(postErrors({ ...base, wantedBy: '2026-12-16' }, fields, [], NOW).wantedBy).toBeUndefined()
  })

  it('asks which role when the person holds several', () => {
    expect(postErrors(base, fields, [seat('s1'), seat('s2')], NOW).seat).toBe('Choose the role you start it as.')
    expect(postErrors({ ...base, fromSeatId: 's2' }, fields, [seat('s1'), seat('s2')], NOW).seat).toBeUndefined()
  })

  it('sends the typed values, the chosen role, and confidential only when the blueprint allows it', () => {
    const form = { ...base, priority: 'urgent' as const, wantedBy: '2026-12-18', confidential: true, fromSeatId: 's2' }
    const seats = [seat('s1'), seat('s2')]
    expect(postPayload(form, fields, seats, true)).toEqual({
      blueprintId: 'bp', title: 'UPI autopay', brief: '', priority: 'urgent', wantedBy: '2026-12-18', confidential: true,
      startValues: { what: 'UPI', why: 'Fewer failures' }, fromSeatId: 's2',
    })
    expect(postPayload(form, fields, seats, false).confidential).toBe(false)
    expect(postPayload({ ...base }, fields, [], true)).toMatchObject({ wantedBy: null, fromSeatId: null, priority: 'normal' })
  })

  it('writes today as a date', () => {
    expect(today(NOW)).toBe('2026-12-16')
  })
})
