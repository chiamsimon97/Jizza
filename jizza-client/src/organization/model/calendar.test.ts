import { describe, expect, it } from 'vitest'
import { calendarText, escalationText, holidayProblem, sortHolidays, workingDaysText } from './calendar'

const h = (id: string, day: string, name: string) => ({ id, workspaceId: 'ws', day, name })

describe('calendar words', () => {
  it('says the working days the way a person would', () => {
    expect(workingDaysText([1, 2, 3, 4, 5])).toBe('Monday to Friday')
    expect(workingDaysText([1, 2, 3, 4, 5, 6, 7])).toBe('every day')
    expect(workingDaysText([1, 3, 5])).toBe('Monday, Wednesday and Friday')
    expect(workingDaysText([2])).toBe('Tuesday')
    expect(workingDaysText([])).toBe('no working days')
  })
  it('puts the hours and the zone beside them', () => {
    expect(calendarText({ tz: 'Asia/Kolkata', days: [1, 2, 3, 4, 5], start: '09:30', end: '18:30' })).toBe('Monday to Friday, 09:30 to 18:30 (Asia/Kolkata)')
  })
  it('names each notice point', () => {
    const lines = escalationText({ queueUnclaimedPct: 25, reminderPct: 75, pastDuePct: 100, upPct: 150 })
    expect(lines).toHaveLength(4)
    expect(lines[1]).toContain('75%')
  })
})

describe('holidays', () => {
  it('sorts by day', () => {
    expect(sortHolidays([h('2', '2027-01-26', 'Republic Day'), h('1', '2026-12-25', 'Christmas')]).map(x => x.id)).toEqual(['1', '2'])
  })
  it('wants a day, a name and a day not yet listed', () => {
    const list = [h('1', '2026-12-25', 'Christmas')]
    expect(holidayProblem('', 'x', list)).toBe('Choose the day.')
    expect(holidayProblem('2026-12-26', ' ', list)).toBe('Give the holiday a name.')
    expect(holidayProblem('2026-12-25', 'Again', list)).toBe('That day is already on the list.')
    expect(holidayProblem('2026-12-26', 'Boxing Day', list)).toBeNull()
  })
})
