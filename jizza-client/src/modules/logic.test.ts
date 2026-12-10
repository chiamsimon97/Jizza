import { describe, expect, it } from 'vitest'
import { compactNumber, group, initialView, measure, narrow, render, series } from './logic'

const rows = [
  { symbol: 'TCS', sector: 'IT', value: 120000, day: 1.2 },
  { symbol: 'INFY', sector: 'IT', value: 80000, day: -0.4 },
  { symbol: 'HDFCBANK', sector: 'Banks', value: 200000, day: 0.1 },
]

describe('page logic', () => {
  it('narrows by page filters, chips and search, and skips filters a row does not carry', () => {
    expect(narrow(rows, [], initialView(undefined), { sector: 'IT' })).toHaveLength(2)
    expect(narrow([{ symbol: 'X' }], [], initialView(undefined), { sector: 'IT' })).toHaveLength(1)
    const v = { ...initialView(undefined), search: 'inf' }
    expect(narrow(rows, [{ field: 'symbol', label: 'Symbol', format: 'text' }], v).map(r => r.symbol)).toEqual(['INFY'])
    const sorted = narrow(rows, [], { ...initialView(undefined), sort: { field: 'value', dir: 'desc' } })
    expect(sorted[0].symbol).toBe('HDFCBANK')
  })

  it('groups, measures and charts', () => {
    expect(group(rows, 'sector').map(g => [g.key, g.rows.length])).toEqual([['IT', 2], ['Banks', 1]])
    expect(measure(rows, 'sum', 'value')).toBe(400000)
    expect(measure(rows, 'count')).toBe(3)
    const s = series(rows, 'sector', 'sum', 'value')
    expect(s.find(p => p.label === 'IT')?.value).toBe(200000)
  })

  it('writes big numbers the Indian way and fills templates', () => {
    expect(compactNumber(520000)).toBe('5.2 L')
    expect(compactNumber(25000000)).toBe('2.5 Cr')
    expect(render('Sell {{ row.symbol }}?', { row: rows[0] })).toBe('Sell TCS?')
  })
})
