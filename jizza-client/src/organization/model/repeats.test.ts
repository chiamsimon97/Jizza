import { describe, expect, it } from 'vitest'
import { emptyRepeat, formOfRepeat, repeatInput, repeatProblem, scheduleText } from './repeats'
import type { BlueprintRepeat } from '@/organization/templateTypes'

const repeat: BlueprintRepeat = {
  id: 'r1', blueprintId: 'b1', title: 'Monthly bills', startValues: { due: { daysAfterPosting: 7 }, note: 'rent' }, fromSeatId: 's1',
  fromSeatTitle: 'Parent', fromHolder: 'Asha', schedule: { every: 'monthly', day: 1 }, nextAt: null, on: false, lastPostedAt: null, templateOrigin: 'family', createdAt: '2026-01-01T00:00:00Z',
}

describe('repeats', () => {
  it('says the schedule in words', () => {
    expect(scheduleText({ every: 'daily' })).toBe('Every working day')
    expect(scheduleText({ every: 'weekly', day: 1 })).toBe('Every Monday')
    expect(scheduleText({ every: 'weekly', day: 7 })).toBe('Every Sunday')
    expect(scheduleText({ every: 'monthly', day: 1 })).toBe('On the 1st of every month')
    expect(scheduleText({ every: 'monthly', day: 12 })).toBe('On the 12th of every month')
    expect(scheduleText({ every: 'monthly', day: 22 })).toBe('On the 22nd of every month')
  })

  it('keeps a "days after posting" value as it is when sent back', () => {
    const body = repeatInput(formOfRepeat(repeat))
    expect(body.startValues).toEqual({ due: { daysAfterPosting: 7 }, note: 'rent' })
    expect(body.schedule).toEqual({ every: 'monthly', day: 1 })
  })

  it('leaves a daily schedule without a day and drops empty values', () => {
    const f = { ...emptyRepeat('s1'), title: ' Daily check ', every: 'daily' as const, startValues: { a: '  ', b: 'x' } }
    const body = repeatInput(f)
    expect(body.schedule).toEqual({ every: 'daily' })
    expect(body.startValues).toEqual({ b: 'x' })
    expect(body.title).toBe('Daily check')
  })

  it('asks for what is missing, and for required values only when it is switched on', () => {
    expect(repeatProblem(emptyRepeat('s1'), [])).toMatch(/title/)
    expect(repeatProblem({ ...emptyRepeat(''), title: 'x' }, [])).toMatch(/seat/)
    expect(repeatProblem({ ...emptyRepeat('s1'), title: 'x', every: 'monthly', day: 32 }, [])).toMatch(/1 to 31/)
    expect(repeatProblem({ ...emptyRepeat('s1'), title: 'x' }, ['amount'])).toBeNull()
    expect(repeatProblem({ ...emptyRepeat('s1'), title: 'x', on: true }, ['amount'])).toMatch(/amount/)
    expect(repeatProblem({ ...emptyRepeat('s1'), title: 'x', on: true, startValues: { amount: '5' } }, ['amount'])).toBeNull()
  })
})
