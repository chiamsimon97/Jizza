import { describe, expect, it } from 'vitest'
import { hoursText, replayRows, replaySummary } from './replay'

const s = (stage: string, who: string | null, hours: number | null = 1) => ({ stage, who, hours })

describe('hoursText', () => {
  it('writes the time in plain words', () => {
    expect(hoursText(0)).toBe('0 min')
    expect(hoursText(0.5)).toBe('30 min')
    expect(hoursText(2)).toBe('2 h')
    expect(hoursText(2.25)).toBe('2 h 15 min')
    expect(hoursText(null)).toBe('—')
    expect(hoursText(-1)).toBe('—')
  })
})

describe('replayRows', () => {
  it('pairs stages by name and marks a different holder', () => {
    const rows = replayRows({ actual: [s('PM', 'Priya'), s('BA', 'Rohit')], replayed: [s('PM', 'Priya'), s('BA', 'Farah')] })
    expect(rows.map(r => [r.stage, r.changed])).toEqual([['PM', false], ['BA', true]])
  })

  it('marks a stage the draft no longer reaches, and one it adds', () => {
    const rows = replayRows({ actual: [s('PM', 'Priya'), s('Old', 'Ann')], replayed: [s('PM', 'Priya'), s('New', 'Bo')] })
    expect(rows.map(r => [r.stage, r.changed, r.then === null, r.now === null])).toEqual([
      ['PM', false, false, false], ['Old', true, false, true], ['New', true, true, false],
    ])
  })

  it('counts a stage a job went through twice once, and does not call a queue a change', () => {
    const rows = replayRows({ actual: [s('PM', 'Priya'), s('PM', 'Priya')], replayed: [s('PM', null)] })
    expect(rows).toHaveLength(1)
    expect(rows[0].changed).toBe(false)
  })
})

describe('replaySummary', () => {
  it('says what changed', () => {
    expect(replaySummary(0, 0)).toMatch(/no finished jobs/)
    expect(replaySummary(0, 3)).toBe('All 3 recent jobs would have gone the same way.')
    expect(replaySummary(0, 1)).toBe('All 1 recent job would have gone the same way.')
    expect(replaySummary(2, 5)).toBe('2 of 5 recent jobs would have gone differently.')
  })
})
