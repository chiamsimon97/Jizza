import { describe, expect, it } from 'vitest'
import type { WaitRow } from '@/organization/panelTypes'
import { busiest, hasActivity, medianText, totals } from './waits'

const row = (extra: Partial<WaitRow> = {}): WaitRow => ({
  blueprintId: 'b', blueprint: 'Feature idea', stageId: 'pm', stage: 'PM', open: 0, medianWorkingMinutes: null, finished: 0, pastDue: 0, sentBack: 0, ...extra,
})

describe('medianText', () => {
  it('says working time in plain words', () => {
    expect(medianText(0)).toBe('under a minute')
    expect(medianText(45)).toBe('45 min')
    expect(medianText(60)).toBe('1 h')
    expect(medianText(150)).toBe('2 h 30 min')
    expect(medianText(null)).toBe('—')
    expect(medianText(undefined)).toBe('—')
    expect(medianText(-3)).toBe('—')
    expect(medianText(Number.NaN)).toBe('—')
  })
})

describe('rows', () => {
  it('keeps only stages where something happened', () => {
    expect([row(), row({ open: 1 }), row({ finished: 2 }), row({ sentBack: 1 })].filter(hasActivity)).toHaveLength(3)
  })

  it('adds up the figures and finds the busiest stage', () => {
    const rows = [row({ open: 2, pastDue: 1 }), row({ stageId: 'ba', stage: 'BA', open: 5, sentBack: 2 }), row({ stageId: 'x', finished: 4 })]
    expect(totals(rows)).toEqual({ open: 7, pastDue: 1, sentBack: 2 })
    expect(busiest(rows)?.stage).toBe('BA')
    expect(busiest([row()])).toBeNull()
    expect(totals([])).toEqual({ open: 0, pastDue: 0, sentBack: 0 })
  })
})
